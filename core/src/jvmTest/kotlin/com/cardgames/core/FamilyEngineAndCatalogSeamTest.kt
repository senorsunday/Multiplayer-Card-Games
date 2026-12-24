package com.cardgames.core

import com.cardgames.core.catalog.*
import com.cardgames.core.deck.*
import com.cardgames.core.families.*
import com.cardgames.core.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class FamilyEngineAndCatalogSeamTest {

    @Test
    fun allDeckSystemsAndAutoMultiDeckScaling() {
        assertEquals(52, DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0).size)
        assertEquals(54, DeckSystems.get(DeckSystemIds.FRENCH_54_JOKERS).buildSinglePack(0, 0).size)
        assertEquals(24, DeckSystems.get(DeckSystemIds.STRIPPED_24).buildSinglePack(0, 0).size)
        assertEquals(32, DeckSystems.get(DeckSystemIds.STRIPPED_32).buildSinglePack(0, 0).size)
        assertEquals(36, DeckSystems.get(DeckSystemIds.STRIPPED_36).buildSinglePack(0, 0).size)
        assertEquals(40, DeckSystems.get(DeckSystemIds.LATIN_40).buildSinglePack(0, 0).size)
        assertEquals(48, DeckSystems.get(DeckSystemIds.LATIN_48).buildSinglePack(0, 0).size)
        assertEquals(48, DeckSystems.get(DeckSystemIds.DOUBLED_48).buildSinglePack(0, 0).size)

        val hanafuda = DeckSystems.get(DeckSystemIds.HANAFUDA_48).buildSinglePack(0, 0)
        assertEquals(48, hanafuda.size)
        assertEquals((1..12).toSet(), hanafuda.map { it.rank }.toSet())
        assertEquals(5, hanafuda.count { it.attr("tier") == "BRIGHT" })

        val tarot = DeckSystems.get(DeckSystemIds.TAROT_78).buildSinglePack(0, 0)
        assertEquals(78, tarot.size)
        assertEquals(21, tarot.count { it.suit == "TRUMP" })
        assertEquals(3, tarot.count { it.attr("oudler") == "true" })

        assertEquals(108, DeckSystems.get(DeckSystemIds.FOUR_COLOR_ACTION_108).buildSinglePack(0, 0).size)
        assertEquals(56, DeckSystems.get(DeckSystemIds.SPECIAL_CLIMBING_56).buildSinglePack(0, 0).size)
        assertEquals(136, DeckSystems.get(DeckSystemIds.MAHJONG_CARD_136).buildSinglePack(0, 0).size)

        // Auto-scaling for 16 players needing 8 cards each (128 cards) -> 3 French 52 decks (156 cards)
        val scaled = DeckScaler.buildScaledDeck(DeckSystemIds.FRENCH_52, seatCount = 16, cardsPerSeat = 8)
        assertEquals(3, scaled.copies)
        assertEquals(156, scaled.cards.size)
        assertEquals(156, scaled.cards.map { it.id }.toSet().size)
    }

    @Test
    fun catalogBrowserFilteringLobbySeatMatchAndJargonFreeFairPlayLabels() {
        val registry = DefaultFamilyRegistry.create()
        val browser = CatalogBrowser(registry)

        // Lobby with 14 players -> automatically filters to all 14+-player presets with HOST_DEALT badge
        val bigLobbyCards = browser.browse(CatalogFilter(lobbySeatCount = 14))
        val expected14Plus = setOf("egyptian-ratscrew", "crazy-eights", "color-shift", "spoons", "cheat", "cuckoo", "baccarat-punto-banco")
        assertEquals(expected14Plus, bigLobbyCards.map { it.preset.id }.toSet())
        assertTrue(bigLobbyCards.all { it.fairPlayMode == FairPlayMode.HOST_DEALT })

        // Filter by Region = East Asia + Hanafuda 48 deck -> finds Hanafuda Koi-Koi and Go-Stop (Hwatu)
        val hanaCards = browser.browse(
            CatalogFilter(
                requiredFacets = mapOf(
                    CatalogFacets.REGION to setOf("East Asia"),
                    CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.HANAFUDA_48)
                )
            )
        )
        assertEquals(setOf("hanafuda-koi-koi", "go-stop-hwatu", "sakura-hanafuda"), hanaCards.map { it.preset.id }.toSet())
        assertTrue(hanaCards.all { it.fairPlayMode == FairPlayMode.PRIVATE_SHUFFLING })

        // Custom user tag on saved Ruleset is searchable via extensible CatalogFacets.USER_TAGS
        val saved = listOf(
            TrickTakingFamily.presets.first { it.id == "briscola" }.defaultRuleset.copy(
                customTags = setOf("grandpa-rules")
            )
        )
        val tagged = browser.browse(
            CatalogFilter(requiredFacets = mapOf(CatalogFacets.USER_TAGS to setOf("grandpa-rules"))),
            savedRulesets = saved
        )
        assertEquals(listOf("briscola"), tagged.map { it.preset.id })

        // Verify dynamic faceted counts update cleanly when filtering by region, family, and query
        val unfiltered = browser.browseWithCounts()
        assertEquals(registry.allPresets().size, unfiltered.totalMatchingWithoutFamilyFilter)
        assertEquals(registry.allFamilies().size, unfiltered.matchingFamilyCount)
        assertEquals(TrickTakingFamily.presets.size, unfiltered.countsByFamily[TrickTakingEngine.FAMILY_ID])

        val latinAmerica = browser.browseWithCounts(
            CatalogFilter(requiredFacets = mapOf(CatalogFacets.REGION to setOf("Latin America")))
        )
        assertEquals(latinAmerica.cards.size, latinAmerica.totalMatchingWithoutFamilyFilter)
        assertTrue(latinAmerica.totalMatchingWithoutFamilyFilter < unfiltered.totalMatchingWithoutFamilyFilter)
        assertEquals(latinAmerica.cards.size, latinAmerica.countsByFamily.values.sum())
        assertEquals(
            latinAmerica.cards.map { it.preset.familyId }.toSet().size,
            latinAmerica.matchingFamilyCount
        )
        assertEquals(
            latinAmerica.cards.size,
            latinAmerica.countsByFacetValue[CatalogFacets.REGION]?.get("Latin America")
        )
        // A region that is NOT selected keeps its own count, so the user can see what adding it would show
        val eastAsiaAlone = browser.browseWithCounts(
            CatalogFilter(requiredFacets = mapOf(CatalogFacets.REGION to setOf("East Asia")))
        )
        assertTrue(eastAsiaAlone.cards.isNotEmpty())
        assertTrue(eastAsiaAlone.cards.size > latinAmerica.cards.count { "East Asia" in it.preset.effectiveTags[CatalogFacets.REGION].orEmpty() })
        assertEquals(
            "Non-selected region count must stay available under the Latin America filter",
            eastAsiaAlone.cards.size,
            latinAmerica.countsByFacetValue[CatalogFacets.REGION]?.get("East Asia")
        )

        // Adding a family filter keeps sibling family counts intact while narrowing region facet counts to that family
        val latinTricks = browser.browseWithCounts(
            CatalogFilter(
                familyId = TrickTakingEngine.FAMILY_ID,
                requiredFacets = mapOf(CatalogFacets.REGION to setOf("Latin America"))
            )
        )
        assertEquals(latinAmerica.totalMatchingWithoutFamilyFilter, latinTricks.totalMatchingWithoutFamilyFilter)
        assertEquals(latinTricks.cards.size, latinTricks.countsByFamily[TrickTakingEngine.FAMILY_ID])
        assertEquals(
            latinTricks.cards.size,
            latinTricks.countsByFacetValue[CatalogFacets.REGION]?.get("Latin America")
        )

        // Search query updates both family counts and region counts
        val canastaSearch = browser.browseWithCounts(CatalogFilter(query = "canasta"))
        assertTrue(canastaSearch.cards.isNotEmpty())
        assertEquals(canastaSearch.cards.size, canastaSearch.totalMatchingWithoutFamilyFilter)
        assertEquals(canastaSearch.cards.size, canastaSearch.countsByFamily.values.sum())

        // Verify 100% parity and searchable Difficulty, Suggested Minimum Age & Estimated Duration tags across all 300 presets
        val allPresetIds = registry.allPresets().map { it.id }.toSet()
        assertEquals(
            "PresetClassificationCatalog must cover every preset 1-to-1",
            allPresetIds,
            PresetClassificationCatalog.registeredPresetIds()
        )
        assertEquals(registry.allPresets().size, unfiltered.countsByFacetValue[CatalogFacets.DIFFICULTY].orEmpty().values.sum())
        assertEquals(registry.allPresets().size, unfiltered.countsByFacetValue[CatalogFacets.MIN_AGE].orEmpty().values.sum())
        assertEquals(registry.allPresets().size, unfiltered.countsByFacetValue[CatalogFacets.SESSION_LENGTH].orEmpty().values.sum())

        // Verify Batch 10 Sid Sackson classics (Issues #8 & #9) and Batch 11 low-count-tag boosters are discoverable
        val sacksonExpectedIds = setOf(
            "polish-bezique", "rubicon-bezique", "mate-capellen", "le-truc",
            "sampen", "khanhoo", "kowah", "zetema", "totit", "haggle-sackson"
        )
        val batch11ExpectedIds = setOf(
            "lora-balkan", "rentz-romanian", "canadian-salad", "bismarck-swedish",
            "fifty-one-commerce", "screw-your-neighbor", "dam-cameroon",
            "pishe-pasha", "cinquillo-spanish",
            "rang-milanti", "money-floos",
            "csapd-le-csacsi", "aluette-signals",
            "elewenjewe", "casita-robada"
        )
        assertTrue(allPresetIds.containsAll(sacksonExpectedIds))
        assertTrue(allPresetIds.containsAll(batch11ExpectedIds))
        assertTrue(browser.browse(CatalogFilter(query = "elewenjewe")).any { it.preset.id == "elewenjewe" })
        assertTrue(browser.browse(CatalogFilter(query = "rentz")).any { it.preset.id == "rentz-romanian" })
        assertTrue(browser.browse(CatalogFilter(query = "rang milanti")).any { it.preset.id == "rang-milanti" })

        // Filter by Difficulty = Expert -> finds Bridge, Skat, Doppelkopf, etc.
        val expertBrowse = browser.browseWithCounts(
            CatalogFilter(requiredFacets = mapOf(CatalogFacets.DIFFICULTY to setOf(DifficultyLevel.EXPERT.label)))
        )
        assertTrue(expertBrowse.cards.isNotEmpty())
        assertTrue(expertBrowse.cards.any { it.preset.id == "contract-bridge" })
        assertTrue(expertBrowse.cards.all { it.preset.difficultyLevel == DifficultyLevel.EXPERT })
        assertEquals(expertBrowse.cards.size, expertBrowse.countsByFacetValue[CatalogFacets.DIFFICULTY]?.get("Expert"))

        // Filter by Suggested Minimum Age = 4+ -> finds Go Fish, War, Crazy Eights, etc.
        val age4Browse = browser.browseWithCounts(
            CatalogFilter(requiredFacets = mapOf(CatalogFacets.MIN_AGE to setOf(SuggestedMinAge.AGE_4.label)))
        )
        assertTrue(age4Browse.cards.any { it.preset.id == "go-fish" })
        assertTrue(age4Browse.cards.any { it.preset.id == "war-battle" })
        assertTrue(age4Browse.cards.all { it.preset.suggestedMinAge == SuggestedMinAge.AGE_4 })

        // Filter by maxSuggestedMinAge = 6 -> returns all 4+ and 6+ games only
        val kidFriendly = browser.browse(CatalogFilter(maxSuggestedMinAge = 6))
        assertTrue(kidFriendly.size > age4Browse.cards.size)
        assertTrue(kidFriendly.all { it.preset.suggestedMinAge.years <= 6 })

        // Filter by Estimated Duration = Quick (<10 min) -> finds Spy Swap, GOPS, War, Beggar-My-Neighbor, etc.
        val quickBrowse = browser.browseWithCounts(
            CatalogFilter(requiredFacets = mapOf(CatalogFacets.SESSION_LENGTH to setOf(EstimatedDuration.QUICK.label)))
        )
        assertTrue(quickBrowse.cards.isNotEmpty())
        assertTrue(quickBrowse.cards.any { it.preset.id == "spy-swap-quartets" })
        assertTrue(quickBrowse.cards.any { it.preset.id == "gops-goofspiel" })
        assertTrue(quickBrowse.cards.all { it.preset.estimatedDuration == EstimatedDuration.QUICK })
        assertEquals(
            quickBrowse.cards.size,
            quickBrowse.countsByFacetValue[CatalogFacets.SESSION_LENGTH]?.get(EstimatedDuration.QUICK.label)
        )

        // Filter by maxEstimatedMinutes = 20 -> returns only Quick (<10 min) and Short (10–20 min) games
        val twentyMinOrLess = browser.browse(CatalogFilter(maxEstimatedMinutes = 20))
        assertTrue(twentyMinOrLess.size > quickBrowse.cards.size)
        assertTrue(twentyMinOrLess.all { it.preset.estimatedDuration.maxMinutes <= 20 })

        // Free-text query matches difficulty, age & duration labels directly
        val queryAge18 = browser.browse(CatalogFilter(query = "18+"))
        assertTrue(queryAge18.any { it.preset.id == "texas-holdem" })
        assertTrue(queryAge18.all { it.preset.suggestedMinAge == SuggestedMinAge.AGE_18 })

        val queryExpert = browser.browse(CatalogFilter(query = "expert"))
        assertTrue(queryExpert.any { it.preset.id == "skat" })

        val queryQuickTime = browser.browse(CatalogFilter(query = "<10 min"))
        assertTrue(queryQuickTime.isNotEmpty())
        assertTrue(queryQuickTime.all { it.preset.estimatedDuration == EstimatedDuration.QUICK })

        val queryExtendedTime = browser.browse(CatalogFilter(query = "60+ min"))
        assertTrue(queryExtendedTime.any { it.preset.id == "calypso" })
        assertTrue(queryExtendedTime.all { it.preset.estimatedDuration == EstimatedDuration.EXTENDED })

        // Verify PlayerCountOption live counts and primary trio filtering (Players + Duration + Difficulty)
        val playerCounts = unfiltered.countsByFacetValue[CatalogFacets.PLAYER_COUNT].orEmpty()
        assertEquals(PlayerCountOption.entries.size, playerCounts.size)
        assertTrue((playerCounts[PlayerCountOption.TWO.label] ?: 0) > 100)
        assertTrue((playerCounts[PlayerCountOption.FOUR.label] ?: 0) > 200)
        assertTrue((playerCounts[PlayerCountOption.SEVEN_PLUS.label] ?: 0) > 30)

        val twoPlayerQuickEasy = browser.browseWithCounts(
            CatalogFilter(
                requiredFacets = mapOf(
                    CatalogFacets.PLAYER_COUNT to setOf(PlayerCountOption.TWO.label),
                    CatalogFacets.SESSION_LENGTH to setOf(EstimatedDuration.QUICK.label),
                    CatalogFacets.DIFFICULTY to setOf(DifficultyLevel.EASY.label)
                )
            )
        )
        assertTrue(twoPlayerQuickEasy.cards.isNotEmpty())
        assertTrue(
            twoPlayerQuickEasy.cards.all {
                it.preset.supportsSeatCount(2) &&
                    it.preset.estimatedDuration == EstimatedDuration.QUICK &&
                    it.preset.difficultyLevel == DifficultyLevel.EASY
            }
        )
        assertEquals(
            twoPlayerQuickEasy.cards.size,
            twoPlayerQuickEasy.countsByFacetValue[CatalogFacets.PLAYER_COUNT]?.get(PlayerCountOption.TWO.label)
        )

        val sevenPlusBrowse = browser.browse(
            CatalogFilter(requiredFacets = mapOf(CatalogFacets.PLAYER_COUNT to setOf(PlayerCountOption.SEVEN_PLUS.label)))
        )
        assertTrue(sevenPlusBrowse.isNotEmpty())
        assertTrue(sevenPlusBrowse.all { it.preset.maxPlayers >= 7 })

        // Verify GameNightRecommender (3-tap picker, Surprise Me, Similar Games — Issue #18)
        val recommender = GameNightRecommender(registry)
        val familyRecs = recommender.recommend(GameNightQuery(playerCount = 4, maxMinutes = 20, vibe = GameNightVibe.FAMILY), limit = 5)
        assertEquals(5, familyRecs.size)
        assertTrue(familyRecs.all { it.preset.supportsSeatCount(4) && it.preset.estimatedDuration.maxMinutes <= 20 })
        val stratRecs = recommender.recommend(GameNightQuery(playerCount = 4, maxMinutes = 120, vibe = GameNightVibe.STRATEGIC), limit = 5)
        assertTrue("Strategic vibe must recommend at least one game", stratRecs.isNotEmpty())
        assertTrue(stratRecs.all { it.preset.difficultyLevel in setOf(DifficultyLevel.HARD, DifficultyLevel.EXPERT) })
        val surprise = recommender.surpriseMe(
            filter = CatalogFilter(requiredFacets = mapOf(CatalogFacets.DIFFICULTY to setOf(DifficultyLevel.EASY.label))),
            rng = Random(42)
        )
        assertNotNull(surprise)
        assertEquals(DifficultyLevel.EASY, surprise!!.difficultyLevel)
        val similarToSpades = recommender.similarGames("spades", limit = 4)
        assertEquals(4, similarToSpades.size)
        assertTrue(similarToSpades.none { it.id == "spades" })

        // Verify zero technical jargon in player-facing Fair-Play labels & descriptions
        val bannedJargon = listOf("mental poker", "elliptic", "star topology", "commutativ", "sha-256", "ed25519")
        for (mode in FairPlayMode.entries) {
            val combined = "${mode.title} ${mode.shortBadge} ${mode.plainEnglishExplanation}".lowercase()
            for (term in bannedJargon) {
                assertFalse("Jargon '$term' leaked into FairPlayMode.${mode.name}", term in combined)
            }
        }
    }

    @Test
    fun trickTakingSpadesHeartsBriscolaEuchreAndOhHellInvariants() {
        val rng = Random(7)

        // 1. Spades full 4-player AI Deal completes cleanly
        val spadesRules = TrickTakingFamily.presets.first { it.id == "spades" }.defaultRuleset
        val deck52 = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0).shuffled(rng)
        var state = TrickTakingEngine.createDeal(spadesRules, seatCount = 4, shuffledCards = deck52, bids = mapOf(0 to 3, 1 to 3, 2 to 4, 3 to 3))
        val ais = (0..3).map { TrickTakingAiPlayer(tier = 3 + it * 2, rng = Random(it + 10)) }
        var spadesTurns = 0
        while (!state.isDealComplete && spadesTurns++ < 52) {
            val seat = state.activeSeatIndex
            val card = ais[seat].chooseCard(state, seat)
            state = TrickTakingEngine.playCard(state, seat, card)
        }
        assertTrue("Spades deal stalled (last active seat ${state.activeSeatIndex})", state.isDealComplete)
        assertEquals(13, state.tricksWon.values.sum())
        assertEquals(4, TrickTakingEngine.scoreDeal(state).size)

        // 2. Briscola (Latin 40): free-play (mustFollowSuit=false), Ace=11 & Three=10, total 120 points
        val latin40 = DeckSystems.get(DeckSystemIds.LATIN_40).buildSinglePack(0, 0)
        assertEquals(120, latin40.sumOf { TrickTakingEngine.briscolaCardPoints(it) })
        val briscolaRules = familyEngineRules(TrickTakingFamily.presets.first { it.id == "briscola" })
        var briscolaState = TrickTakingEngine.createDeal(briscolaRules, seatCount = 2, shuffledCards = latin40.shuffled(rng), cardsPerSeatOverride = 19)
        var briscolaTurns = 0
        while (!briscolaState.isDealComplete && briscolaTurns++ < 40) {
            val seat = briscolaState.activeSeatIndex
            // Free-play means ALL cards in hand are always legal
            assertEquals(briscolaState.hands.getValue(seat).size, TrickTakingEngine.legalPlays(briscolaState, seat).size)
            briscolaState = TrickTakingEngine.playCard(briscolaState, seat, ais[seat].chooseCard(briscolaState, seat))
        }
        assertTrue("Briscola deal stalled (last active seat ${briscolaState.activeSeatIndex})", briscolaState.isDealComplete)
        val briscolaScores = TrickTakingEngine.scoreDeal(briscolaState)
        assertTrue(briscolaScores.values.sum() in 100..120)

        // 3. Euchre (Stripped 24): Right Bower (J♠) > Left Bower (J♣) > A♠ when Spades are trump
        val euchreRules = familyEngineRules(TrickTakingFamily.presets.first { it.id == "euchre" })
        val pack24 = DeckSystems.get(DeckSystemIds.STRIPPED_24).buildSinglePack(0, 0)
        val rightBower = pack24.first { it.suit == "SPADES" && it.rank == 11 }
        val leftBower = pack24.first { it.suit == "CLUBS" && it.rank == 11 }
        val aceSpades = pack24.first { it.suit == "SPADES" && it.rank == 14 }
        assertTrue(
            TrickTakingEngine.cardPower(rightBower, "HEARTS", "SPADES", euchreRules) >
                TrickTakingEngine.cardPower(leftBower, "HEARTS", "SPADES", euchreRules)
        )
        assertTrue(
            TrickTakingEngine.cardPower(leftBower, "HEARTS", "SPADES", euchreRules) >
                TrickTakingEngine.cardPower(aceSpades, "HEARTS", "SPADES", euchreRules)
        )

        // 4. Oh Hell Screw-the-Dealer rejects bid making sum equal totalTricks
        val ohHellRules = TrickTakingFamily.presets.first { it.id == "oh-hell" }.defaultRuleset
        assertFalse(TrickTakingEngine.isBidLegalForDealer(ohHellRules, existingBidsSum = 5, candidateBid = 2, totalTricks = 7))
        assertTrue(TrickTakingEngine.isBidLegalForDealer(ohHellRules, existingBidsSum = 5, candidateBid = 1, totalTricks = 7))
        val noHookRules = ohHellRules.withHouseRule("screwTheDealer", "false")
        assertTrue(TrickTakingEngine.isBidLegalForDealer(noHookRules, existingBidsSum = 5, candidateBid = 2, totalTricks = 7))
    }

    @Test
    fun fishingFamilyHanafudaKoiKoiYakuAndScopaSumCapture() {
        val hanaCards = DeckSystems.get(DeckSystemIds.HANAFUDA_48).buildSinglePack(0, 0)
        val koiRules = FishingFamily.presets.first { it.id == "hanafuda-koi-koi" }.defaultRuleset

        // Five Brights = 10 pts
        val brights = hanaCards.filter { it.attr("tier") == "BRIGHT" }
        assertEquals(10, FishingEngine.evaluateHanafudaYaku(brights, koiRules).sumOf { it.points })

        // Moon Viewing + Cherry Blossom Viewing House Rule toggle
        val viewingSet = listOf(
            hanaCards.first { it.attr("subtype") == "CURTAIN" },
            hanaCards.first { it.attr("subtype") == "MOON" },
            hanaCards.first { it.attr("subtype") == "SAKE_CUP" }
        )
        assertEquals(10, FishingEngine.evaluateHanafudaYaku(viewingSet, koiRules).sumOf { it.points })
        val noViewingRules = koiRules.withHouseRule("viewingYakuEnabled", "false")
        assertEquals(0, FishingEngine.evaluateHanafudaYaku(viewingSet, noViewingRules).sumOf { it.points })

        // Full 2-player AI Hanafuda Koi-Koi Deal completes cleanly
        var hanaState = FishingEngine.createDeal(koiRules, seatCount = 2, shuffledCards = hanaCards.shuffled(Random(21)))
        val ai0 = FishingAiPlayer(tier = 8, rng = Random(1))
        val ai1 = FishingAiPlayer(tier = 4, rng = Random(2))
        // 48 card plays plus a Koi-Koi decision after any of them
        var hanaTurns = 0
        while (!hanaState.isDealComplete && hanaTurns++ < 96) {
            val pending = hanaState.awaitingKoiKoiDecisionForSeat
            if (pending != null) {
                val ai = if (pending == 0) ai0 else ai1
                hanaState = FishingEngine.decideKoiKoi(hanaState, pending, ai.shouldCallKoiKoi(hanaState, pending))
            } else {
                val seat = hanaState.activeSeatIndex
                val ai = if (seat == 0) ai0 else ai1
                hanaState = FishingEngine.playTurn(hanaState, seat, ai.chooseCard(hanaState, seat))
            }
        }
        assertTrue("Koi-Koi deal stalled (last active seat ${hanaState.activeSeatIndex})", hanaState.isDealComplete)
        assertEquals(2, FishingEngine.scoreDeal(hanaState).size)

        // Scopa (Latin 40): subset-sum capture (2 + 5 = 7) when no exact 7 exists
        val latin = DeckSystems.get(DeckSystemIds.LATIN_40).buildSinglePack(0, 0)
        val sevenCoins = latin.first { it.suit == "COINS" && it.rank == 7 }
        val pool = listOf(
            latin.first { it.suit == "CUPS" && it.rank == 2 },
            latin.first { it.suit == "SWORDS" && it.rank == 5 },
            latin.first { it.suit == "BATONS" && it.rank == 4 }
        )
        val options = FishingEngine.findScopaCaptureOptions(sevenCoins, pool)
        assertEquals(1, options.size)
        assertEquals(setOf(2, 5), options.first().map { it.rank }.toSet())

        // Full 2-player AI Scopa Deal completes cleanly
        val scopaRules = FishingFamily.presets.first { it.id == "scopa" }.defaultRuleset
        var scopaState = FishingEngine.createDeal(scopaRules, seatCount = 2, shuffledCards = latin.shuffled(Random(33)))
        var scopaTurns = 0
        while (!scopaState.isDealComplete && scopaTurns++ < 40) {
            val seat = scopaState.activeSeatIndex
            val ai = if (seat == 0) ai0 else ai1
            scopaState = FishingEngine.playTurn(scopaState, seat, ai.chooseCard(scopaState, seat))
        }
        assertTrue("Scopa deal stalled (last active seat ${scopaState.activeSeatIndex})", scopaState.isDealComplete)
        assertEquals(40, scopaState.captured.values.sumOf { it.size })
        assertTrue(FishingEngine.scoreDeal(scopaState).values.sum() >= 3)
    }

    @Test
    fun realTimeReflexRatscrew14PlayersSlapHouseRulesAndReactionCurves() {
        val ersRules = RealTimeReflexFamily.presets.first { it.id == "egyptian-ratscrew" }.defaultRuleset
        val state14 = RealTimeReflexEngine.createRatscrewDeal(ersRules, seatCount = 14, rng = Random(5))
        // 14 players × 8 min cards = 112 -> auto-scaled to 3 decks = 156 cards
        assertEquals(156, state14.stacks.values.sumOf { it.size })

        val deck = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        val kingH = deck.first { it.suit == "HEARTS" && it.rank == 13 }
        val queenS = deck.first { it.suit == "SPADES" && it.rank == 12 }
        val sevenC = deck.first { it.suit == "CLUBS" && it.rank == 7 }
        val sevenD = deck.first { it.suit == "DIAMONDS" && it.rank == 7 }

        // Doubles slappable by default; Marriage disabled by default, enabled via House Rule
        assertTrue(RealTimeReflexEngine.isSlappable(listOf(sevenC, sevenD), ersRules))
        assertFalse(RealTimeReflexEngine.isSlappable(listOf(kingH, queenS), ersRules))
        val marriageRules = ersRules.withHouseRule("slapMarriage", "true")
        assertTrue(RealTimeReflexEngine.isSlappable(listOf(kingH, queenS), marriageRules))

        // Valid slap captures pile; false slap burns cards
        val customState = state14.copy(centerPile = listOf(sevenC, sevenD))
        val (afterValid, wasValid) = RealTimeReflexEngine.applySlap(customState, slapperSeat = 3)
        assertTrue(wasValid)
        assertTrue(afterValid.centerPile.isEmpty())

        val invalidState = state14.copy(centerPile = listOf(sevenC, kingH))
        val (afterFalse, wasValidFalse) = RealTimeReflexEngine.applySlap(invalidState, slapperSeat = 2)
        assertFalse(wasValidFalse)
        assertEquals(3, afterFalse.centerPile.size) // 1 burned card added to pile

        // Speed wrap-around K<->A toggle
        val ace = deck.first { it.suit == "SPADES" && it.rank == 14 }
        val two = deck.first { it.suit == "HEARTS" && it.rank == 2 }
        assertTrue(RealTimeReflexEngine.isSpeedPlayLegal(ace, two, wrapAround = true))
        assertFalse(RealTimeReflexEngine.isSpeedPlayLegal(ace, two, wrapAround = false))

        // Reaction-time AI curves strictly improve from Tier 1 to Tier 10
        assertTrue(RealTimeAiPlayer(1).expectedReactionDelayMs() > RealTimeAiPlayer(5).expectedReactionDelayMs())
        assertTrue(RealTimeAiPlayer(5).expectedReactionDelayMs() > RealTimeAiPlayer(10).expectedReactionDelayMs())
    }

    @Test
    fun inviteLinkCodecAndQrCodeMatrixRoundTrip() {
        val payload = InviteLinkPayload(
            roomCode = "a7k9p2",
            presetId = "spades",
            rulesetCode = "MCG1:abc+123/==",
            manualSdp = "v=0&o=-"
        )
        val encoded = InviteLinkCodec.encode(payload)
        assertTrue(encoded.startsWith("mcg://join?room=A7K9P2"))
        val decoded = InviteLinkCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals("A7K9P2", decoded!!.roomCode)
        assertEquals("spades", decoded.presetId)
        assertEquals("MCG1:abc+123/==", decoded.rulesetCode)
        assertEquals("v=0&o=-", decoded.manualSdp)

        assertNull(InviteLinkCodec.decode("https://example.com/join?room=A7K9P2"))
        assertNull(InviteLinkCodec.decode("mcg://join?room=BAD"))

        // QrCodeMatrix Versions 1..6 & 3 corner finder patterns
        val compact = InviteLinkCodec.encode(InviteLinkPayload("A7K9P2", presetId = "spades"))
        val qr = QrCodeMatrix.encode(compact)
        assertTrue(qr.version in 1..6)
        assertEquals(17 + 4 * qr.version, qr.size)
        // Top-left, top-right, bottom-left finder corners are dark (0,0), (0,size-1), (size-1,0)
        assertTrue(qr.isDark(0, 0))
        assertTrue(qr.isDark(0, qr.size - 1))
        assertTrue(qr.isDark(qr.size - 1, 0))
        // Center of top-left finder (3,3) is dark; ring (1,1) is light
        assertTrue(qr.isDark(3, 3))
        assertFalse(qr.isDark(1, 1))

        // 134 byte-mode characters fill Version 6-L (41×41); uppercase alphanumeric fits even more compactly.
        val maxLenBytes = "x".repeat(QrCodeMatrix.MAX_BYTE_CAPACITY)
        val maxLenQr = QrCodeMatrix.encode(maxLenBytes)
        assertEquals(6, maxLenQr.version)
        assertEquals(41, maxLenQr.size)
        assertEquals(maxLenBytes, QrCodeDecoder.decodeMatrix(maxLenQr))
        val maxLenAlnum = "X".repeat(QrCodeMatrix.MAX_BYTE_CAPACITY)
        val alnumQr = QrCodeMatrix.encode(maxLenAlnum)
        assertTrue(
            "Expected uppercase alphanumeric payload to use a smaller QR version than byte mode (${alnumQr.version} vs ${maxLenQr.version})",
            alnumQr.version < maxLenQr.version
        )
        assertEquals(maxLenAlnum, QrCodeDecoder.decodeMatrix(alnumQr))
    }

    @Test
    fun catalogLocalizationRegistryLoadsAll300PresetsAndFallsBackCleanly() {
        val registry = DefaultFamilyRegistry.create()
        val allPresets = registry.allPresets()
        val enBundle = CatalogLocalizationRegistry.loadBundle("en")
        assertEquals("en", enBundle.locale)
        assertEquals(allPresets.size, enBundle.presets.size)
        for (preset in allPresets) {
            val text = CatalogLocalizationRegistry.resolvePreset(preset.id, "en")
            assertNotNull("Missing en.json entry for ${preset.id}", text)
            assertEquals(preset.displayName, text!!.displayName)
            assertTrue("Blank summary in en.json for ${preset.id}", text.summary.isNotBlank())
            assertEquals("Expected 5 tutorial steps in en.json for ${preset.id}", 5, text.tutorialStepTitles.size)
        }

        // Spanish overlay overrides flagship games & facets, while untranslated presets fall back cleanly to English
        val esSpades = CatalogLocalizationRegistry.resolvePreset("spades", "es-MX")
        assertNotNull(esSpades)
        assertEquals("Picas (Spades)", esSpades!!.displayName)
        assertEquals("Fácil", CatalogLocalizationRegistry.resolveFacetValue(CatalogFacets.DIFFICULTY, "Easy", "es"))

        // Fallback for a missing translation, using a controlled overlay (test resource catalog/i18n/eo.json):
        // "skat" has no entry at all and "spades" has a blank summary.
        val fixture = CatalogLocalizationRegistry.loadBundle("eo")
        assertEquals("eo", fixture.locale)
        assertNull("Fixture must lack a skat entry", fixture.presets["skat"])
        val english = { id: String -> CatalogLocalizationRegistry.resolvePreset(id, "en")!! }
        assertEquals("Missing entry falls back to English", english("skat"), CatalogLocalizationRegistry.resolvePreset("skat", "eo"))
        val partial = CatalogLocalizationRegistry.resolvePreset("spades", "eo")!!
        assertEquals("Pikoj", partial.displayName)
        assertEquals("Blank field falls back to English", english("spades").summary, partial.summary)

        // Unknown locale cleanly falls back to English
        val unknownLocale = CatalogLocalizationRegistry.resolvePreset("spades", "zz-ZZ")
        assertEquals("Spades", unknownLocale!!.displayName)

        // System locale auto-detection & explicit override (Issue #10)
        assertEquals(14, CatalogLocalizationRegistry.supportedLocales.size)
        assertEquals("es", CatalogLocalizationRegistry.resolveEffectiveLocale("system", "es-MX").code)
        assertEquals("fr", CatalogLocalizationRegistry.resolveEffectiveLocale("system", "fr-CA").code)
        assertEquals("zh", CatalogLocalizationRegistry.resolveEffectiveLocale("system", "zh-Hans-CN").code)
        assertEquals("uk", CatalogLocalizationRegistry.resolveEffectiveLocale("system", "uk-UA").code)
        assertEquals("yue", CatalogLocalizationRegistry.resolveEffectiveLocale("system", "yue-Hant-HK").code)
        assertEquals("yue", CatalogLocalizationRegistry.resolveEffectiveLocale("system", "zh-HK").code)
        assertEquals("yue", CatalogLocalizationRegistry.resolveEffectiveLocale("system", "zh-Hant-MO").code)
        assertEquals("tl", CatalogLocalizationRegistry.resolveEffectiveLocale("system", "tl-PH").code)
        assertEquals("tl", CatalogLocalizationRegistry.resolveEffectiveLocale("system", "fil-PH").code)
        assertEquals("hi", CatalogLocalizationRegistry.resolveEffectiveLocale("system", "hi-IN").code)
        val arLocale = CatalogLocalizationRegistry.resolveEffectiveLocale("system", "ar-EG")
        assertEquals("ar", arLocale.code)
        assertTrue(arLocale.isRtl)
        assertEquals("en", CatalogLocalizationRegistry.resolveEffectiveLocale("system", "sv-SE").code)
        assertEquals("ja", CatalogLocalizationRegistry.resolveEffectiveLocale("ja", "es-MX").code)

        // All 14 shipped locale bundles parse cleanly with localized difficulty & flagship games
        for (option in CatalogLocalizationRegistry.supportedLocales) {
            val bundle = CatalogLocalizationRegistry.loadBundle(option.code)
            assertEquals(option.code, bundle.locale)
            assertTrue("Missing difficulty facets for ${option.code}", bundle.facets[CatalogFacets.DIFFICULTY].orEmpty().size >= 4)
            assertNotNull("Missing spades entry for ${option.code}", CatalogLocalizationRegistry.resolvePreset("spades", option.code))
        }

        // CatalogBrowser supports searching by localized title across scripts including uk, yue, tl, hi
        val browser = CatalogBrowser(registry)
        assertTrue(browser.browse(CatalogFilter(query = "Picas", localeTag = "es")).any { it.preset.id == "spades" })
        assertTrue(browser.browse(CatalogFilter(query = "スペード", localeTag = "ja")).any { it.preset.id == "spades" })
        assertTrue(browser.browse(CatalogFilter(query = "سبيدز", localeTag = "ar")).any { it.preset.id == "spades" })
        assertTrue(browser.browse(CatalogFilter(query = "Дурень", localeTag = "uk")).any { it.preset.id == "durak" })
        assertTrue(browser.browse(CatalogFilter(query = "Калабріас", localeTag = "uk")).any { it.preset.id == "kalabrias" })
        assertTrue(browser.browse(CatalogFilter(query = "Деберць", localeTag = "uk")).any { it.preset.id == "deberts-kharkiv" })
        assertTrue(browser.browse(CatalogFilter(query = "Дев'ятка", localeTag = "uk")).any { it.preset.id == "devyatka-ukrainian-nine" })
        assertTrue(browser.browse(CatalogFilter(query = "П'яниця", localeTag = "uk")).any { it.preset.id == "pianytsia-ukrainian" })
        assertTrue(browser.browse(CatalogFilter(query = "鋤大弟", localeTag = "yue")).any { it.preset.id == "big-two" })
        assertTrue(browser.browse(CatalogFilter(query = "Espada", localeTag = "tl")).any { it.preset.id == "spades" })
        assertTrue(browser.browse(CatalogFilter(query = "तीन पत्ती", localeTag = "hi")).any { it.preset.id == "teen-patti" })
    }

    @Test
    fun glossaryHouseRuleFormattingAndFunFactsCoverage() {
        // Glossary covers required core terms and supports search & related links
        assertTrue(CardGameGlossary.entries.size >= 35)
        for (term in listOf("trick", "trump", "shoot the moon", "bower")) {
            val hits = CardGameGlossary.search(term)
            assertTrue("Glossary missing search match for '$term'", hits.isNotEmpty())
        }
        for (entry in CardGameGlossary.entries) {
            assertTrue("Blank definition for ${entry.id}", entry.definition.isNotBlank())
            assertTrue("Blank example for ${entry.id}", entry.example.isNotBlank())
            for (rel in entry.relatedTermIds) {
                assertNotNull("Broken relatedTermId '$rel' in ${entry.id}", CardGameGlossary.getById(rel))
            }
        }

        // Every HouseRuleSpec option across all 10 families formats without CAPS_WITH_UNDERSCORE and has rich explanation
        val registry = DefaultFamilyRegistry.create()
        val capsUnderscoreRegex = Regex("^[A-Z0-9]+_[A-Z0-9_]+$")
        for (family in registry.allFamilies()) {
            for (spec in family.familyHouseRuleSpecs) {
                for (raw in spec.allowedValues) {
                    val label = HouseRuleFormatter.formatOptionLabel(spec, raw)
                    assertFalse(
                        "Raw CAPS_WITH_UNDERSCORE leaked for ${spec.key}=$raw -> '$label'",
                        capsUnderscoreRegex.matches(label) || label.contains('_')
                    )
                    val explanation = HouseRuleFormatter.explainSelection(spec, raw)
                    assertTrue(
                        "Explanation too short for ${spec.key}=$raw: '$explanation'",
                        explanation.length >= 25
                    )
                }
            }
        }

        // Every one of all 300 games has at least one non-blank historical/cultural fun fact
        for (preset in registry.allPresets()) {
            val lore = preset.historyAndLore
            assertTrue("Missing funFacts for ${preset.id}", lore.funFacts.isNotEmpty())
            assertTrue("Blank funFact in ${preset.id}", lore.funFacts.all { it.length >= 30 })
        }

        // Verify all 14 locales load 40 localized glossary entries & localized HouseRule labels without CAPS_WITH_UNDERSCORE
        for (loc in CatalogLocalizationRegistry.supportedLocales) {
            val locEntries = CardGameGlossary.entriesForLocale(loc.code)
            assertEquals("Expected 40 glossary entries for ${loc.code}", 40, locEntries.size)
            assertTrue(locEntries.all { it.term.isNotBlank() && it.definition.isNotBlank() && it.example.isNotBlank() })
            if (loc.code != "en") {
                assertNotEquals("Expected localized 'trick' term for ${loc.code}", "Trick", CardGameGlossary.getById("trick", loc.code)!!.term)
            }
            for (family in registry.allFamilies()) {
                for (spec in family.familyHouseRuleSpecs) {
                    for (raw in spec.allowedValues) {
                        val label = HouseRuleFormatter.formatOptionLabel(spec, raw, loc.code)
                        assertFalse("Leaked CAPS_WITH_UNDERSCORE in ${loc.code} for ${spec.key}=$raw -> '$label'", capsUnderscoreRegex.matches(label) || label.contains('_'))
                        val expl = HouseRuleFormatter.explainSelection(spec, raw, loc.code)
                        assertTrue("Blank explanation in ${loc.code} for ${spec.key}=$raw", expl.isNotBlank())
                    }
                }
            }
        }
        // Bilingual glossary search works in native scripts & English
        assertTrue(CardGameGlossary.search("triunfo", localeTag = "es").any { it.id == "trump" })
        assertTrue(CardGameGlossary.search("atout", localeTag = "fr").any { it.id == "trump" })
        assertTrue(CardGameGlossary.search("切り札", localeTag = "ja").any { it.id == "trump" })
        assertTrue(CardGameGlossary.search("主牌", localeTag = "zh").any { it.id == "trump" })
        assertTrue(CardGameGlossary.search("حكم", localeTag = "ar").any { it.id == "trump" })
        assertTrue(CardGameGlossary.search("으뜸패", localeTag = "ko").any { it.id == "trump" })
        assertTrue(CardGameGlossary.search("козир", localeTag = "uk").any { it.id == "trump" })
        assertTrue(CardGameGlossary.search("王牌", localeTag = "yue").any { it.id == "trump" })
        assertTrue(CardGameGlossary.search("trunfo", localeTag = "tl").any { it.id == "trump" })
        assertTrue(CardGameGlossary.search("तुरुप", localeTag = "hi").any { it.id == "trump" })
    }
}
