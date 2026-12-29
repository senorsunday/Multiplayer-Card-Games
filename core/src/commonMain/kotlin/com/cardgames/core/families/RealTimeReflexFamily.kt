package com.cardgames.core.families

import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.GameFamilyEngine
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckScaler
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.games.withOwnRules
import com.cardgames.core.model.*
import kotlin.random.Random

/** Only a stop for packs that chase each other for ever; a real game ends long before. */
private const val MAX_FLIPS = 3000

data class RatscrewState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val stacks: Map<Int, List<Card>>,
    val centerPile: List<Card>,
    val activeSeatIndex: Int,
    val challengeOwnerSeat: Int? = null,
    val challengeChancesLeft: Int = 0,
    val flipsPlayed: Int = 0,
    val pendingChallengeAwardSeat: Int? = null
) {
    val activeSeatsWithCards: List<Int> get() = stacks.filterValues { it.isNotEmpty() }.keys.sorted()
    val winnerSeat: Int?
        get() {
            val live = activeSeatsWithCards
            if (live.size <= 1) {
                // Keep a slappable pile open so a player who just played their last card can still slap back in
                if (flipsPlayed < MAX_FLIPS && RealTimeReflexEngine.isSlappable(centerPile, ruleset)) {
                    return null
                }
                // A face-card challenge is still open against the only seat with cards: let that
                // defender respond (the challenger may yet win the pile and return to play).
                val owner = challengeOwnerSeat
                val defender = live.singleOrNull()
                if (flipsPlayed < MAX_FLIPS && owner != null && defender != null && defender != owner) {
                    return null
                }
                return live.singleOrNull() ?: pendingChallengeAwardSeat ?: challengeOwnerSeat ?: 0
            }
            return if (flipsPlayed >= MAX_FLIPS) stacks.maxByOrNull { it.value.size }?.key else null
        }
}

/**
 * Parameterized Real-Time & Reflex Engine.
 * Proves Real-Time play, Host-Dealt arbitration, >10-player auto-multi-deck scaling, and Same-Device Split-Table.
 */
object RealTimeReflexEngine {
    const val FAMILY_ID = "real-time-reflex"

    fun createRatscrewDeal(
        ruleset: Ruleset,
        seatCount: Int,
        rng: Random = Random.Default,
        preShuffledCards: List<Card>? = null
    ): RatscrewState {
        val shuffled = if (preShuffledCards != null && preShuffledCards.size >= seatCount) {
            preShuffledCards
        } else {
            val scaled = DeckScaler.buildScaledDeck(
                deckSystemId = ruleset.deckSystemId,
                seatCount = seatCount,
                cardsPerSeat = ruleset.intRule("minCardsPerSeat", 8),
                explicitCopies = ruleset.deckCopiesOverride,
                customSuits = AdventurousHouseRules.parseCustomSuits(ruleset)
            )
            scaled.cards.shuffled(rng)
        }
        val stacks = (0 until seatCount).associateWith { mutableListOf<Card>() }
        shuffled.forEachIndexed { idx, card -> stacks.getValue(idx % seatCount) += card }
        return RatscrewState(
            ruleset = ruleset,
            seatCount = seatCount,
            stacks = stacks,
            centerPile = emptyList(),
            activeSeatIndex = 0
        )
    }

    fun faceCardChallengeCount(card: Card): Int = when (card.rank) {
        14 -> 4 // Ace
        13 -> 3 // King
        12 -> 2 // Queen
        11 -> 1 // Jack
        else -> 0
    }

    /**
     * Checks whether the current center pile matches any enabled House-Rule slap pattern.
     */
    fun isSlappable(pile: List<Card>, ruleset: Ruleset): Boolean {
        if (pile.isEmpty()) return false
        val top = pile.last()
        // Slapjack is about the Jacks alone, until a house rule adds something else to slap.
        val jacksOnly = ruleset.boolRule("slapJacksOnly", false)
        if (jacksOnly && top.rank == 11) return true
        if (pile.size < 2) return false
        val prev = pile[pile.size - 2]

        if (ruleset.boolRule("slapDoubles", !jacksOnly) && top.rank == prev.rank) return true
        if (ruleset.boolRule("slapSandwich", !jacksOnly) && pile.size >= 3 && top.rank == pile[pile.size - 3].rank) return true
        if (ruleset.boolRule("slapTopBottom", false) && top.rank == pile.first().rank) return true
        if (ruleset.boolRule("slapTens", false) && top.rank <= 10 && prev.rank <= 10 && top.rank + prev.rank == 10) return true
        if (ruleset.boolRule("slapMarriage", false) &&
            setOf(top.rank, prev.rank) == setOf(12, 13)
        ) return true
        return false
    }

    fun flipCard(state: RatscrewState, seatIndex: Int): RatscrewState =
        settleExhaustedTable(flipCardUnsettled(state, seatIndex), seatIndex)

    /**
     * When nobody has a card left and no slap window is open, the pile goes to whoever has won it: the open
     * face-card challenger, or else the seat whose flip closed the last slap window.
     */
    private fun settleExhaustedTable(state: RatscrewState, lastFlipperSeat: Int): RatscrewState {
        if (state.activeSeatsWithCards.isNotEmpty() || state.centerPile.isEmpty()) return state
        if (state.pendingChallengeAwardSeat != null || isSlappable(state.centerPile, state.ruleset)) return state
        val recipient = state.challengeOwnerSeat ?: lastFlipperSeat
        return state.copy(
            stacks = state.stacks + (recipient to state.stacks[recipient].orEmpty() + state.centerPile),
            centerPile = emptyList(),
            activeSeatIndex = recipient,
            challengeOwnerSeat = null,
            challengeChancesLeft = 0
        )
    }

    private fun flipCardUnsettled(state: RatscrewState, seatIndex: Int): RatscrewState {
        require(state.winnerSeat == null) { "Match already has a winner" }
        require(seatIndex == state.activeSeatIndex) { "Not Seat $seatIndex's turn to flip" }

        val updatedStacks = state.stacks.toMutableMap()
        var basePile = state.centerPile
        if (state.pendingChallengeAwardSeat != null) {
            val owner = state.pendingChallengeAwardSeat
            updatedStacks[owner] = updatedStacks.getValue(owner) + basePile
            basePile = emptyList()
        }

        val stack = updatedStacks.getValue(seatIndex)
        require(stack.isNotEmpty()) { "Seat $seatIndex has no cards" }

        val card = stack.first()
        updatedStacks[seatIndex] = stack.drop(1)
        val updatedPile = basePile + card

        val nextFlips = state.flipsPlayed + 1
        // Snap (and Slapjack) have no face-card challenge: only matching slaps take the pile.
        val challengesEnabled = !state.ruleset.boolRule("slapJacksOnly", false) &&
            state.ruleset.boolRule("faceCardChallenges", true)
        val challenge = if (challengesEnabled) faceCardChallengeCount(card) else 0
        if (challenge > 0) {
            return state.copy(
                stacks = updatedStacks,
                centerPile = updatedPile,
                activeSeatIndex = nextSeatWithCards(updatedStacks, seatIndex, state.seatCount),
                challengeOwnerSeat = seatIndex,
                challengeChancesLeft = challenge,
                pendingChallengeAwardSeat = null,
                flipsPlayed = nextFlips
            )
        }

        if (state.challengeOwnerSeat != null) {
            val remaining = state.challengeChancesLeft - 1
            // The tribute also ends when its defender has no card left to answer with.
            if (remaining <= 0 || updatedStacks.getValue(seatIndex).isEmpty()) {
                val owner = state.challengeOwnerSeat
                // If the final challenge flip created a slappable pattern, keep the pile on table for a slap window.
                // At the flip cap no slap can follow, so the challenger takes the pile before the deal is scored.
                if (nextFlips < MAX_FLIPS && isSlappable(updatedPile, state.ruleset)) {
                    return state.copy(
                        stacks = updatedStacks,
                        centerPile = updatedPile,
                        activeSeatIndex = owner,
                        challengeOwnerSeat = null,
                        challengeChancesLeft = 0,
                        pendingChallengeAwardSeat = owner,
                        flipsPlayed = nextFlips
                    )
                }
                updatedStacks[owner] = updatedStacks.getValue(owner) + updatedPile
                return state.copy(
                    stacks = updatedStacks,
                    centerPile = emptyList(),
                    activeSeatIndex = owner,
                    challengeOwnerSeat = null,
                    challengeChancesLeft = 0,
                    pendingChallengeAwardSeat = null,
                    flipsPlayed = nextFlips
                )
            }
            return state.copy(
                stacks = updatedStacks,
                centerPile = updatedPile,
                activeSeatIndex = if (updatedStacks.getValue(seatIndex).isNotEmpty()) seatIndex else nextSeatWithCards(updatedStacks, seatIndex, state.seatCount),
                challengeChancesLeft = remaining,
                pendingChallengeAwardSeat = null,
                flipsPlayed = nextFlips
            )
        }

        return state.copy(
            stacks = updatedStacks,
            centerPile = updatedPile,
            activeSeatIndex = nextSeatWithCards(updatedStacks, seatIndex, state.seatCount),
            pendingChallengeAwardSeat = null,
            flipsPlayed = nextFlips
        )
    }

    /**
     * Resolves an arbitrated slap claim: valid slap captures the pile; false slap burns cards to the bottom.
     */
    fun applySlap(state: RatscrewState, slapperSeat: Int): Pair<RatscrewState, Boolean> {
        val updatedStacks = state.stacks.toMutableMap()
        if (isSlappable(state.centerPile, state.ruleset)) {
            updatedStacks[slapperSeat] = updatedStacks.getValue(slapperSeat) + state.centerPile
            return state.copy(
                stacks = updatedStacks,
                centerPile = emptyList(),
                activeSeatIndex = slapperSeat,
                challengeOwnerSeat = null,
                challengeChancesLeft = 0,
                pendingChallengeAwardSeat = null
            ) to true
        } else {
            val burnCount = state.ruleset.intRule("falseSlapBurn", 1)
            val stack = updatedStacks.getValue(slapperSeat)
            val burned = stack.take(burnCount)
            updatedStacks[slapperSeat] = stack.drop(burned.size)
            val owner = state.challengeOwnerSeat
            if (owner != null && slapperSeat == state.activeSeatIndex && slapperSeat != owner &&
                updatedStacks.getValue(slapperSeat).isEmpty()
            ) {
                // The challenge's responder burned their last card: they can no longer answer, so the challenger
                // wins the pile (after a slap window if the burn left a slappable pattern).
                val pile = burned + state.centerPile
                if (isSlappable(pile, state.ruleset)) {
                    return state.copy(
                        stacks = updatedStacks,
                        centerPile = pile,
                        activeSeatIndex = owner,
                        challengeOwnerSeat = null,
                        challengeChancesLeft = 0,
                        pendingChallengeAwardSeat = owner
                    ) to false
                }
                updatedStacks[owner] = updatedStacks.getValue(owner) + pile
                return state.copy(
                    stacks = updatedStacks,
                    centerPile = emptyList(),
                    activeSeatIndex = owner,
                    challengeOwnerSeat = null,
                    challengeChancesLeft = 0,
                    pendingChallengeAwardSeat = null
                ) to false
            }
            val nextActive = if (updatedStacks.getValue(state.activeSeatIndex).isNotEmpty()) {
                state.activeSeatIndex
            } else {
                nextSeatWithCards(updatedStacks, state.activeSeatIndex, state.seatCount)
            }
            return state.copy(
                stacks = updatedStacks,
                centerPile = burned + state.centerPile,
                activeSeatIndex = nextActive
            ) to false
        }
    }

    fun isSpeedPlayLegal(card: Card, pileTop: Card, wrapAround: Boolean): Boolean {
        val diff = kotlin.math.abs(card.rank - pileTop.rank)
        if (diff == 1) return true
        return wrapAround && setOf(card.rank, pileTop.rank) == setOf(2, 14)
    }

    private fun nextSeatWithCards(stacks: Map<Int, List<Card>>, current: Int, seatCount: Int): Int {
        for (offset in 1..seatCount) {
            val candidate = (current + offset) % seatCount
            if (stacks[candidate].orEmpty().isNotEmpty()) return candidate
        }
        return current
    }
}

/**
 * Human-calibrated reaction-time AI for Real-Time games (Tiers 1..10).
 */
class RealTimeAiPlayer(val tier: Int) {
    init {
        require(tier in 1..10)
    }

    /**
     * Expected base reaction delay in milliseconds (Tier 1 ~950ms beginner -> Tier 10 ~185ms expert).
     */
    fun expectedReactionDelayMs(): Long = (1035L - tier * 85L).coerceAtLeast(180L)
}

object RealTimeReflexFamily : GameFamilyEngine {
    override val familyId: String = RealTimeReflexEngine.FAMILY_ID
    override val displayName: String = "Real-Time & Reflex"
    override val description: String = "Fast-action simultaneous slapping and racing games supporting Same-Device Split-Table and large Host-Dealt P2P rooms."

    override val familyHouseRuleSpecs: List<HouseRuleSpec> = listOf(
        HouseRuleSpec("slapDoubles", "Slap Doubles", "Two consecutive matching ranks are slappable.", "true", listOf("true", "false")),
        HouseRuleSpec("slapSandwich", "Slap Sandwiches", "Two matching ranks separated by one card are slappable.", "true", listOf("true", "false")),
        HouseRuleSpec("slapTopBottom", "Slap Top-Bottom", "Top card matching bottom card of pile is slappable.", "false", listOf("true", "false")),
        HouseRuleSpec("slapTens", "Slap Adds-to-10", "Two consecutive number cards adding to 10 are slappable.", "false", listOf("true", "false")),
        HouseRuleSpec("slapMarriage", "Slap Marriage (K+Q)", "Consecutive King and Queen are slappable.", "false", listOf("true", "false")),
        HouseRuleSpec("falseSlapBurn", "False-Slap Burn", "Cards burned to bottom of pile on a false slap.", "1", listOf("1", "2")),
        HouseRuleSpec("speedWrapAround", "A↔2 Wrap-Around", "Let an Ace connect to a 2 (as well as to a King) in Speed.", "true", listOf("true", "false")),
        HouseRuleSpec("warFaceDownCount", "War Tie Face-Down Cards", "Number of face-down cards laid during a War tie (1 = Classic, 3 = Standard US, 4 = Quadruple War).", "1", listOf("1", "3", "4"))
    )

    override val presets: List<PresetMetadata> = listOf(
        PresetMetadata(
            id = "egyptian-ratscrew",
            familyId = familyId,
            displayName = "Egyptian Ratscrew",
            summary = "High-energy face-card duel and slap race scaling automatically to 16+ players with toggleable slap rules.",
            minPlayers = 2,
            maxPlayers = 16,
            recommendedPlayers = setOf(2, 4, 6),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(
                PlayMode.SOLO_AI, PlayMode.SPLIT_TABLE, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P
            ),
            defaultRuleset = Ruleset(
                id = "preset-ers",
                familyId = familyId,
                presetId = "egyptian-ratscrew",
                displayName = "Egyptian Ratscrew",
                deckSystemId = DeckSystemIds.FRENCH_52,
                houseRules = mapOf(
                    "slapDoubles" to "true",
                    "slapSandwich" to "true",
                    "slapTopBottom" to "false",
                    "slapTens" to "false",
                    "slapMarriage" to "false",
                    "falseSlapBurn" to "1"
                )
            ),
            tags = mapOf(
                CatalogFacets.FAMILY to setOf(familyId),
                CatalogFacets.PARTNERSHIP to setOf("Free-for-All"),
                CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52),
                CatalogFacets.REGION to setOf("North America", "Global"),
                CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Split-Table", "Host-Dealt"),
                CatalogFacets.MECHANICS to setOf("Slap/Grab"),
                CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"),
                CatalogFacets.COMPLEXITY to setOf("Easy"),
                CatalogFacets.SKILL_LUCK to setOf("Light / Party"),
                CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
                CatalogFacets.ACCESSIBILITY to setOf("Color-Independent"),
                CatalogFacets.RELATED_GAMES to setOf("speed")
            ),
            quickRules = QuickRules(
                objective = "Collect every card in the deck by winning face-card challenges and slapping valid patterns first.",
                turnFlow = "Take turns flipping the top card face-up; slap anytime a House-Rule pattern appears.",
                scoringSummary = "A=4, K=3, Q=2, J=1 challenge chances; false slap burns 1–2 cards to the pile."
            ),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "speed",
            familyId = familyId,
            displayName = "Speed / Spit",
            summary = "Two-player simultaneous shedding race playing ±1 onto dual center piles.",
            minPlayers = 2,
            maxPlayers = 2,
            recommendedPlayers = setOf(2),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(
                PlayMode.SOLO_AI, PlayMode.SPLIT_TABLE, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P
            ),
            defaultRuleset = Ruleset(
                id = "preset-speed",
                familyId = familyId,
                presetId = "speed",
                displayName = "Speed / Spit",
                deckSystemId = DeckSystemIds.FRENCH_52,
                houseRules = mapOf("speedWrapAround" to "true")
            ),
            tags = mapOf(
                CatalogFacets.FAMILY to setOf(familyId),
                CatalogFacets.PARTNERSHIP to setOf("Free-for-All"),
                CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52),
                CatalogFacets.REGION to setOf("Global"),
                CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Split-Table", "Host-Dealt"),
                CatalogFacets.MECHANICS to setOf("Slap/Grab"),
                CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"),
                CatalogFacets.COMPLEXITY to setOf("Easy"),
                CatalogFacets.SKILL_LUCK to setOf("Light / Party"),
                CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
                CatalogFacets.ACCESSIBILITY to setOf("Color-Independent", "Small Hand Size"),
                CatalogFacets.RELATED_GAMES to setOf("egyptian-ratscrew")
            ),
            quickRules = QuickRules(
                objective = "Be the first player to empty your hand and personal draw stack.",
                turnFlow = "No turns! Simultaneously play cards ±1 in rank onto either center pile.",
                scoringSummary = "First player to empty all cards wins the Deal."
            ),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "nertz", familyId = familyId, displayName = "Nertz / Racing Patience",
            summary = "Simultaneous multiplayer solitaire race where every Seat brings a personal deck to build shared Aces-up foundations.",
            minPlayers = 2, maxPlayers = 12, recommendedPlayers = setOf(4, 6),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-nertz", familyId, "nertz", "Nertz / Racing Patience", DeckSystemIds.FRENCH_52, houseRules = mapOf("blitzPileSize" to "13", "stockFlipCount" to "3")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Slap/Grab"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent"), CatalogFacets.RELATED_GAMES to setOf("speed", "spoons")),
            quickRules = QuickRules("Empty your 13-card Blitz pile first while playing as many cards onto shared Ace-to-King foundations as possible.", "Simultaneously build alternating-color personal columns and shared same-suit foundations.", "+1 pt per card you placed in foundations, -2 pts per card left in your Blitz pile."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "spoons", familyId = familyId, displayName = "Spoons / Pig",
            summary = "Frantic 3–16+ player simultaneous passing race: collect 4-of-a-kind and grab one of the N-1 tokens before someone misses out.",
            minPlayers = 3, maxPlayers = 16, recommendedPlayers = setOf(6, 8, 12),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-spoons", familyId, "spoons", "Spoons / Pig", DeckSystemIds.FRENCH_52, houseRules = mapOf("bluffGrabAllowed" to "false", "spellingElimination" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Global"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Slap/Grab", "Card Passing"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("egyptian-ratscrew", "commodity-pit")),
            quickRules = QuickRules("Assemble 4-of-a-kind (or notice someone grab!) and tap a token before all N-1 are gone.", "Continuously draw/pass 1 card left; once anyone grabs a token, everyone races to grab.", "Last player without a token takes a letter (S-P-O-O-N-S) or is eliminated."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "commodity-pit", familyId = familyId, displayName = "Commodity Exchange (Trading Floor)",
            summary = "Simultaneous 3–12+ player trading floor game where everyone swaps hidden blind bundles of 1–4 cards to corner one commodity.",
            minPlayers = 3, maxPlayers = 12, recommendedPlayers = setOf(5, 6, 8),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-pit", familyId, "commodity-pit", "Commodity Exchange (Trading Floor)", DeckSystemIds.FRENCH_52, houseRules = mapOf("maxTradeSize" to "4")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Card Passing", "Slap/Grab"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent"), CatalogFacets.RELATED_GAMES to setOf("spoons")),
            quickRules = QuickRules("Corner all cards of a single rank/commodity and ring the bell first.", "Simultaneously offer 1–4 identical cards face-down and match trade counts with any player.", "Cornering a commodity scores its face value; first to 500 wins."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "snap", familyId = familyId, displayName = "Snap",
            summary = "Classic 2–12+ player instant-reflex slapping game: call SNAP the millisecond two matching ranks hit the table!",
            minPlayers = 2, maxPlayers = 12, recommendedPlayers = setOf(2, 4, 6),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.SPLIT_TABLE, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-snap", familyId, "snap", "Snap", DeckSystemIds.FRENCH_52, houseRules = mapOf("slapDoubles" to "true", "slapSandwich" to "false", "falseSlapBurn" to "1", "faceCardChallenges" to "false")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Global"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Split-Table", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Slap/Grab"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("egyptian-ratscrew", "speed")),
            quickRules = QuickRules("Win the entire deck by slapping matching ranks faster than everyone else.", "Take turns flipping your top card; slap immediately on any matching rank!", "Fastest verified slap wins the pile; false slap burns a card."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "lightning-deck-race", familyId = familyId, displayName = "Lightning Deck Race (4-Color Blitz)",
            summary = "Original 4-color simultaneous 1-to-10 speed patience race with a 10-card personal Blitz stack and shared center piles!",
            minPlayers = 2, maxPlayers = 8, recommendedPlayers = setOf(4, 6),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-lightning-race", familyId, "lightning-deck-race", "Lightning Deck Race (4-Color Blitz)", DeckSystemIds.FOUR_COLOR_ACTION_108, houseRules = mapOf("blitzPileSize" to "10")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FOUR_COLOR_ACTION_108), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Slap/Grab", "Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent"), CatalogFacets.RELATED_GAMES to setOf("nertz", "speed")),
            quickRules = QuickRules("Empty your 10-card personal Blitz pile and yell BLITZ while stacking 1–10 by color onto shared center piles!", "No turns—everyone plays simultaneously onto shared same-color 1→10 piles and personal 3-card posts.", "+1 pt per center card you played, -2 pts per card left in your Blitz stack; first to 75 wins!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "slapjack", familyId = familyId, displayName = "Slapjack",
            summary = "Accessible 2–12 player family-favorite real-time reflex game: slap the center stack first whenever a Jack hits the table!",
            minPlayers = 2, maxPlayers = 12, recommendedPlayers = setOf(2, 4, 6),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.SPLIT_TABLE, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-slapjack", familyId, "slapjack", "Slapjack", DeckSystemIds.FRENCH_52, houseRules = mapOf("slapJacksOnly" to "true", "slapDoubles" to "false", "slapSandwich" to "false", "falseSlapBurn" to "1")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Global"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Split-Table", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Slap/Grab"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent", "Small Hand Size", "One-Handed Friendly"), CatalogFacets.RELATED_GAMES to setOf("snap", "egyptian-ratscrew")),
            quickRules = QuickRules("Capture all 52 cards by being the fastest hand to slap every flipped Jack!", "Flip cards quickly into the center; only slap when a Jack appears (or burn a card on a false slap).", "First player to collect the whole deck wins."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "california-speed", familyId = familyId, displayName = "California Speed",
            summary = "High-velocity 2-player simultaneous 8-pile matching race: slam cards onto ANY matching pair across the table at lightning speed!",
            minPlayers = 2, maxPlayers = 2, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.SPLIT_TABLE, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-cal-speed", familyId, "california-speed", "California Speed", DeckSystemIds.FRENCH_52, houseRules = mapOf("tablePiles" to "8")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Split-Table", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Slap/Grab"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("speed", "snap")),
            quickRules = QuickRules("Be the first player to empty your 26-card personal stack across 8 shared table piles!", "Whenever 2+ of the 8 face-up piles share a rank, race to slap new cards on top of them simultaneously!", "When all 8 piles show distinct ranks, scoop your side's 4 piles and deal fresh until someone empties out."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "four-of-a-kind-dash", familyId = familyId, displayName = "Four-of-a-Kind Dash (Secret Agent)",
            summary = "Frantic 2–6 player real-time swapping dash: race to turn all six of your personal 4-card piles into 4-of-a-kind sets via a shared pool!",
            minPlayers = 2, maxPlayers = 6, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-dash-4oak", familyId, "four-of-a-kind-dash", "Four-of-a-Kind Dash (Secret Agent)", DeckSystemIds.FRENCH_52, houseRules = mapOf("pilesPerSeat" to "6")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Global"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Slap/Grab", "Card Passing"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent"), CatalogFacets.RELATED_GAMES to setOf("spoons", "kemps", "speed")),
            quickRules = QuickRules("Turn all 6 of your 4-card personal piles into 4-of-a-kind sets and hit the buzzer first!", "Inspect 1 pile at a time and rapidly swap cards with the 4-card shared center pool—no turns!", "First player with all 6 completed quartets wins the Match."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "spit", familyId = familyId, displayName = "Spit (2-Player Tableau Speed)",
            summary = "Classic head-to-head 52-card simultaneous race clearing 5 face-down tableau stacks onto two central Spit piles—then slapping the smaller pile!",
            minPlayers = 2, maxPlayers = 2, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.SPLIT_TABLE, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-spit", familyId, "spit", "Spit (2-Player Tableau Speed)", DeckSystemIds.FRENCH_52, houseRules = mapOf("tableauPiles" to "5")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America", "Global"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Slap/Grab"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent"), CatalogFacets.RELATED_GAMES to setOf("speed", "california-speed", "nertz")),
            quickRules = QuickRules("Clear all 5 of your tableau stacks and your Spit stockpile first to run completely out of cards!", "Both players call 'Spit!' to flip center starters, then simultaneously play ±1 cards from their 5 stacks onto either center pile!", "First to clear their tableau slaps the smaller Spit pile to keep fewer cards for the next round; 0 cards wins!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "pig-race", familyId = familyId, displayName = "Pig (Silent Quartet Party Race)",
            summary = "Hilarious 3–13 player simultaneous card-passing quartet race where the first to 4-of-a-kind quietly signals—and the last to notice earns a letter of P-I-G!",
            minPlayers = 3, maxPlayers = 13, recommendedPlayers = setOf(5, 8),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-pig", familyId, "pig-race", "Pig (Silent Quartet Party Race)", DeckSystemIds.FRENCH_52, houseRules = mapOf("eliminationWord" to "PIG")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America", "Global"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Slap/Grab", "Card Passing"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("spoons", "kemps", "four-of-a-kind-dash")),
            quickRules = QuickRules("Collect 4-of-a-kind, trigger the silent Signal, and never be the last Seat to react!", "Everyone simultaneously passes 1 unwanted card left until someone hits 4-of-a-kind and triggers Signal—everyone else scrambles to react!", "Last player to tap Signal gains a letter (P → I → G); spelling PIG eliminates you."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "racing-demon", familyId = familyId, displayName = "Racing Demon (British Nertz)",
            summary = "Britain's frantic 2–6 player simultaneous multi-deck solitaire dash racing to empty your 13-card Demon pile onto shared center Aces!",
            minPlayers = 2, maxPlayers = 6, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-racing-demon", familyId, "racing-demon", "Racing Demon (British Nertz)", DeckSystemIds.FRENCH_52, houseRules = mapOf("demonPileSize" to "13")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Slap/Grab", "Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent"), CatalogFacets.RELATED_GAMES to setOf("nertz", "spit", "speed")),
            quickRules = QuickRules("Empty your 13-card Demon pile first, shout 'Out!', and score +1 per center card minus 2× leftover Demon cards!", "Everyone plays their own 52-card pack simultaneously—building alternating-color columns and racing Aces up to Kings in the shared center!", "+1 pt per card placed on shared center piles, -2 pts per card left in your Demon pile; first to 100 wins!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "beggar-my-neighbor", familyId = familyId, displayName = "Beggar-My-Neighbor (Strip Jack Naked)",
            summary = "19th-century Britain's classic rapid-fire face-card payment duel where Jacks demand 1, Queens 2, Kings 3, and Aces 4—until one player captures the whole deck!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.SPLIT_TABLE, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-beggar-neighbor", familyId, "beggar-my-neighbor", "Beggar-My-Neighbor (Strip Jack Naked)", DeckSystemIds.FRENCH_52, houseRules = mapOf("faceCardTribute" to "true", "slapDoubles" to "false", "slapSandwich" to "false")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe", "Global"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Slap/Grab"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent", "One-Handed Friendly"), CatalogFacets.RELATED_GAMES to setOf("egyptian-ratscrew", "snap", "slapjack")),
            quickRules = QuickRules("Bankrupt every opponent by capturing all 52 cards via relentless court-card tribute chains!", "Flip top cards rapidly; if a court card drops (J=1, Q=2, K=3, A=4), the next player pays tribute cards unless they counter with another court card!", "If the defender flips all tribute cards with no court card, the challenger sweeps the entire center stack!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "war-battle", familyId = familyId, displayName = "War (Classic & Quadruple War)",
            summary = "Iconic 2–4 player head-to-head card battle—flip top cards simultaneously and clash in dramatic tie-breaking 'Wars' (configurable 1, 3, or 4 face-down cards)!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.SPLIT_TABLE, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-war", familyId, "war-battle", "War (Classic & Quadruple War)", DeckSystemIds.FRENCH_52, houseRules = mapOf("warFaceDownCount" to "1")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Global", "North America"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Split-Table", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Battle / Flip"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent", "One-Handed Friendly", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("beggar-my-neighbor", "egyptian-ratscrew", "snap")),
            quickRules = QuickRules("Capture every card in the deck by winning simultaneous high-card flips and multi-card War ties!", "Both players flip their top card (Ace high); on a tie, declare 'I Declare War!', lay 1 (Classic), 3, or 4 (Quadruple War) cards face down, then flip 1 face up to take the entire pile!", "First player to capture all 52 cards (or force an opponent out of cards during a War) wins!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "spy-swap-quartets", familyId = familyId, displayName = "Spy Swap (6-Packet Quartet Race)",
            summary = "Frantic 2–3 player real-time Commerce race: peek 1 of your six 4-card packets at a time and trade 1-for-1 with the center until EVERY packet holds 4-of-a-kind!",
            minPlayers = 2, maxPlayers = 3, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.SPLIT_TABLE, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-spy-swap", familyId, "spy-swap-quartets", "Spy Swap (6-Packet Quartet Race)", DeckSystemIds.FRENCH_52, houseRules = mapOf("packetsPerPlayer" to "6", "centerFaceUpCount" to "4")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America", "Global"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Split-Table", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Slap/Grab", "Memory"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10 min)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("kemps", "spoons", "speed")),
            quickRules = QuickRules("Turn all 6 of your face-down 4-card packets (4 packets in 3-player!) into matching 4-of-a-kind books before your rival!", "Simultaneous play with ZERO turns: pick up 1 packet at a time, swap 1 card with the 4 face-up center cards, set that packet back down, and race to the next!", "First player to complete 4-of-a-kind in every packet shouts 'Complete!' and wins on the spot!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "rang-milanti", familyId = familyId, displayName = "Rang Milanti (Bengali Suit-Match Flip)",
            summary = "Bangladesh & West Bengal's joyful first card game for kids 4+: flip cards anti-clockwise onto one pile—matching the top SUIT sweeps the whole stack and earns a streak flip!",
            minPlayers = 2, maxPlayers = 8, recommendedPlayers = setOf(2, 4, 6),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.SPLIT_TABLE, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-rang-milanti", familyId, "rang-milanti", "Rang Milanti (Bengali Suit-Match Flip)", DeckSystemIds.FRENCH_52, houseRules = mapOf("matchSuitOnly" to "true", "streakFlipOnCapture" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("South Asia"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Split-Table", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Battle / Flip", "Slap/Grab"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10 min)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("One-Handed Friendly", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("war-battle", "snap", "beggar-my-neighbor")),
            quickRules = QuickRules("Collect the largest stack of captured cards by flipping matching suits onto the center pile!", "Flip your top card face-up anti-clockwise: ONLY suit matters! Match the previous card's suit to scoop the ENTIRE center pile AND flip again immediately!", "Player with the most captured cards (or last remaining deck) wins!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "money-floos", familyId = familyId, displayName = "Money / Floos (Arab Bank-Card Capture)",
            summary = "Egypt, Jordan & Syria's lively 2-player kids' reflex-capture duel: snap matching numeral flips fast, and spend your banked Kings, Queens & Jacks to buy back cards whenever you run dry!",
            minPlayers = 2, maxPlayers = 2, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.SPLIT_TABLE, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-money-floos", familyId, "money-floos", "Money / Floos (Arab Bank-Card Capture)", DeckSystemIds.FRENCH_52, houseRules = mapOf("pictureCardBank" to "true", "sevenDiamondsSweeps" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Middle East", "Africa"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Split-Table", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Slap/Grab", "Battle / Flip"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10 min)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent", "One-Handed Friendly"), CatalogFacets.RELATED_GAMES to setOf("snap", "basra", "beggar-my-neighbor")),
            quickRules = QuickRules("Capture EVERY numeral card AND every banked King, Queen, and Jack from your opponent!", "Each player banks 2 K, 2 Q, and 2 J face-up and flips 20 numeral cards (A–10) fast onto a shared pile: match the top rank to scoop the pile—and spend banked Court cards to buy fresh cards if you run out!", "First player to leave their opponent with zero numeral AND zero bank cards wins!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        // Batch 12: Ukrainian Traditional Classics
        PresetMetadata(
            id = "pianytsia-ukrainian", familyId = familyId, displayName = "Pianytsia (Ukrainian 36-Card Six-Beats-Ace War)",
            summary = "Every Ukrainian childhood's fastest 36-card battle deck game! Flip cards simultaneously in a high-speed War duel with one thrilling folk twist: the humble 6 BEATS the mighty Ace!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            supportedPlayModes = setOf(PlayMode.SOLO_AI, PlayMode.SPLIT_TABLE, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P),
            defaultRuleset = Ruleset("preset-pianytsia-ukrainian", familyId, "pianytsia-ukrainian", "Pianytsia (Ukrainian 36-Card Six-Beats-Ace War)", DeckSystemIds.STRIPPED_36, houseRules = mapOf("warFaceDownCount" to "1", "sixBeatsAce" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_36), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Real-Time Reflex", "Split-Table", "Host-Dealt"), CatalogFacets.MECHANICS to setOf("Battle / Flip"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10 min)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("Color-Independent", "One-Handed Friendly", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("war-battle", "beggar-my-neighbor", "durak")),
            quickRules = QuickRules("Capture all 36 cards from your opponents' stacks by winning rapid-fire card flips and tie-breaker 'Spory' (Wars)!", "Split a 36-card pack (6–A) equally; everyone flips their top card simultaneously—higher card takes the pile, EXCEPT a 6 slays an Ace! Ties trigger a 1-down, 1-up battle for the entire stake!", "Last player holding cards (or first to collect all 36!) wins the Match!"),
            houseRuleSpecs = familyHouseRuleSpecs
        )
    ).plus(MoreGamesPresets.of(familyId)).map { it.withOwnRules() }
}
