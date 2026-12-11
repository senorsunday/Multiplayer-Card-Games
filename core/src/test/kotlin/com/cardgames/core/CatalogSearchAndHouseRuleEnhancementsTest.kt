package com.cardgames.core

import com.cardgames.core.catalog.CatalogBrowser
import com.cardgames.core.catalog.CatalogFilter
import com.cardgames.core.catalog.PresetAliasCatalog
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.WarSubEngine
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.families.SheddingClimbingEngine
import com.cardgames.core.families.TrickTakingEngine
import com.cardgames.core.model.AdventurousHouseRules
import com.cardgames.core.model.HouseRuleTransformationCatalog
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class CatalogSearchAndHouseRuleEnhancementsTest {

    private val registry = DefaultFamilyRegistry.create()
    private val browser = CatalogBrowser(registry)

    private fun testCard(id: Int, suit: String, rank: Int, code: String): Card =
        Card(id = id, deckSystemId = DeckSystemIds.FRENCH_52, copyIndex = 0, suit = suit, rank = rank, code = code, displayName = code)

    // --- Issue #29: Normalized Search & Game Aliases ---

    @Test
    fun normalizedSearchMatchesHyphensSpacesNumbersAndApostrophes() {
        assertEquals(
            CatalogBrowser.normalizeForSearch("5-card"),
            CatalogBrowser.normalizeForSearch("5 card")
        )
        assertEquals(
            CatalogBrowser.normalizeForSearch("5-card"),
            CatalogBrowser.normalizeForSearch("five card")
        )
        assertEquals(
            CatalogBrowser.normalizeForSearch("five-card draw"),
            CatalogBrowser.normalizeForSearch("5 card draw")
        )

        val q1 = browser.browse(CatalogFilter(query = "5-card")).map { it.preset.id }.toSet()
        val q2 = browser.browse(CatalogFilter(query = "5 card")).map { it.preset.id }.toSet()
        val q3 = browser.browse(CatalogFilter(query = "five card")).map { it.preset.id }.toSet()
        assertTrue("Expected 5-Card Draw in $q1", "five-card-draw" in q1)
        assertEquals("5-card and 5 card must return identical results", q1, q2)
        assertEquals("5-card and five card must return identical results", q1, q3)

        val holdem1 = browser.browse(CatalogFilter(query = "holdem")).map { it.preset.id }
        val holdem2 = browser.browse(CatalogFilter(query = "Hold'em")).map { it.preset.id }
        assertTrue("Expected texas-holdem for 'holdem', got $holdem1", "texas-holdem" in holdem1)
        assertTrue("Expected texas-holdem for 'Hold'em', got $holdem2", "texas-holdem" in holdem2)
    }

    @Test
    fun alternativeNamesFindExpectedGamesAndSurfaceMatchedAlias() {
        val cases = listOf(
            "21" to "blackjack",
            "Pontoon" to "blackjack",
            "Four Color Action" to "color-shift",
            "Bullshit" to "cheat",
            "Thirteen" to "tien-len",
            "Deuces" to "big-two",
            "Paplu" to "indian-rummy",
            "Rikiki" to "oh-hell",
            "Podkidnoy" to "durak",
            "Klaverjassen" to "klaverjas",
            "Koi Koi" to "hanafuda-koi-koi",
            "66" to "schnapsen"
        )
        for ((query, expectedId) in cases) {
            val cards = browser.browse(CatalogFilter(query = query))
            val match = cards.firstOrNull { it.preset.id == expectedId }
            assertNotNull("Expected alias query '$query' to match preset '$expectedId' (got ${cards.map { it.preset.id }})", match)
        }

        // Verify matchedAlias is populated when the primary displayName didn't directly contain the alias
        val colorShiftCard = browser.browse(CatalogFilter(query = "Draw Four")).first { it.preset.id == "color-shift" }
        assertNotNull("Expected matchedAlias for alias-only search 'Draw Four'", colorShiftCard.matchedAlias)

        // Verify catalog coverage: aliases catalog covers wide set of real presets
        val allIds = registry.allPresets().map { it.id }.toSet()
        val withAliases = registry.allPresets().count { it.aliases.isNotEmpty() }
        assertTrue("Expected >= 80 presets with alternative names, got $withAliases", withAliases >= 80)
        assertTrue(PresetAliasCatalog.aliasesFor("texas-holdem").isNotEmpty())
        assertTrue("texas-holdem" in allIds)
    }

    // --- Issue #30: House-Rule Game Transformations ---

    @Test
    fun defaultRulesetsDoNotTriggerFalseTransformations() {
        for (preset in registry.allPresets()) {
            val active = HouseRuleTransformationCatalog.activeTransformation(preset, preset.defaultRuleset)
            assertNull("Preset ${preset.id} default ruleset should not show an active transformation banner", active)
        }
    }

    @Test
    fun houseRulesTriggerSubtextAndTopBannerTransformations() {
        val durak = registry.getPreset("durak")!!
        val passingSpec = durak.houseRuleSpecs.first { it.key == "durakPassingEnabled" }
        assertNotNull(
            "Durak passing rule row should show transformation hint even before toggled",
            HouseRuleTransformationCatalog.hintForRuleRow(durak, passingSpec, "true")
        )
        val durakTransform = HouseRuleTransformationCatalog.activeTransformation(
            durak, durak.defaultRuleset.withHouseRule("durakPassingEnabled", "false")
        )
        assertNotNull(durakTransform)
        assertEquals("Classic Podkidnoy Durak", durakTransform!!.targetGameName)

        val perevodnoy = registry.getPreset("perevodnoy-durak-kyiv")!!
        val perevodnoyToDurak = HouseRuleTransformationCatalog.activeTransformation(
            perevodnoy, perevodnoy.defaultRuleset.withHouseRule("durakPassingEnabled", "false")
        )
        assertEquals("durak", perevodnoyToDurak?.targetPresetId)

        val holdem = registry.getPreset("texas-holdem")!!
        val shortDeck = HouseRuleTransformationCatalog.activeTransformation(
            holdem, holdem.defaultRuleset.copy(deckSystemId = DeckSystemIds.STRIPPED_36)
        )
        assertEquals("short-deck-6-plus", shortDeck?.targetPresetId)

        val manila = HouseRuleTransformationCatalog.activeTransformation(
            holdem, holdem.defaultRuleset.copy(deckSystemId = DeckSystemIds.STRIPPED_32)
        )
        assertEquals("manila-holdem", manila?.targetPresetId)

        val omaha = registry.getPreset("omaha")!!
        val omahaHiLo = HouseRuleTransformationCatalog.activeTransformation(
            omaha, omaha.defaultRuleset.withHouseRule("rankingSystem", "HI_LO_8_OR_BETTER")
        )
        assertEquals("omaha-hi-lo", omahaHiLo?.targetPresetId)

        val gin = registry.getPreset("gin-rummy")!!
        val straightGin = HouseRuleTransformationCatalog.activeTransformation(
            gin, gin.defaultRuleset.withHouseRule("knockThreshold", "0")
        )
        assertEquals("Straight Gin", straightGin?.targetGameName)

        val scum = registry.getPreset("scum-warlords")!!
        val daifugo = HouseRuleTransformationCatalog.activeTransformation(
            scum, scum.defaultRuleset.withHouseRule("revolutionEnabled", "true")
        )
        assertEquals("daifugo-tycoon", daifugo?.targetPresetId)

        val president = registry.getPreset("president")!!
        val classicPres = HouseRuleTransformationCatalog.activeTransformation(
            president, president.defaultRuleset.withHouseRule("revolutionEnabled", "false")
        )
        assertEquals("scum-warlords", classicPres?.targetPresetId)

        val ers = registry.getPreset("egyptian-ratscrew")!!
        val beggar = HouseRuleTransformationCatalog.activeTransformation(
            ers,
            ers.defaultRuleset
                .withHouseRule("slapDoubles", "false")
                .withHouseRule("slapSandwich", "false")
        )
        assertEquals("beggar-my-neighbor", beggar?.targetPresetId)
        // Either slap rule left on keeps it Ratscrew.
        for (stillOn in listOf("slapDoubles", "slapSandwich")) {
            val oneOff = if (stillOn == "slapDoubles") "slapSandwich" else "slapDoubles"
            val partial = HouseRuleTransformationCatalog.activeTransformation(
                ers,
                ers.defaultRuleset.withHouseRule(oneOff, "false").withHouseRule(stillOn, "true")
            )
            assertNotEquals("Only $oneOff off must not become Beggar-My-Neighbor", "beggar-my-neighbor", partial?.targetPresetId)
        }

        val pinochle = registry.getPreset("pinochle")!!
        val doublePinochle = HouseRuleTransformationCatalog.activeTransformation(
            pinochle, pinochle.defaultRuleset.copy(deckCopiesOverride = 2)
        )
        assertEquals("double-deck-pinochle", doublePinochle?.targetPresetId)

        val canasta = registry.getPreset("canasta")!!
        val samba = HouseRuleTransformationCatalog.activeTransformation(
            canasta, canasta.defaultRuleset.copy(deckCopiesOverride = 3)
        )
        assertEquals("samba-canasta", samba?.targetPresetId)
    }

    // --- Issue #31: Adventurous House Rules (Multi-Deck, Deck Swap, Reverse Rank) ---

    @Test
    fun adventurousHouseRulesGateNonSwappableDecksSafely() {
        val koiKoi = registry.getPreset("hanafuda-koi-koi")!!
        assertTrue(AdventurousHouseRules.compatibleDeckSwaps(koiKoi).isEmpty())

        val spades = registry.getPreset("spades")!!
        assertTrue(AdventurousHouseRules.allowedDeckCopies(spades).containsAll(listOf(null, 1, 2, 3)))
        assertTrue(AdventurousHouseRules.compatibleDeckSwaps(spades).any { it.deckSystemId == DeckSystemIds.FIVE_SUIT_65 })
        assertTrue(AdventurousHouseRules.supportsReverseRankOrder(spades))
    }

    @Test
    fun reverseRankOrderInvertsTrickTakingClimbingAndWarHierarchy() {
        val spades = registry.getPreset("spades")!!
        val reversedRuleset = spades.defaultRuleset.withHouseRule("reverseRankOrder", "true")
        val twoOfHearts = testCard(1, "HEARTS", 2, "2H")
        val aceOfHearts = testCard(2, "HEARTS", 14, "AH")

        assertTrue(
            TrickTakingEngine.cardPower(aceOfHearts, "HEARTS", "SPADES", spades.defaultRuleset) >
                TrickTakingEngine.cardPower(twoOfHearts, "HEARTS", "SPADES", spades.defaultRuleset)
        )
        assertTrue(
            "Reverse Rank Order should make 2♥ beat A♥ in trick-taking",
            TrickTakingEngine.cardPower(twoOfHearts, "HEARTS", "SPADES", reversedRuleset) >
                TrickTakingEngine.cardPower(aceOfHearts, "HEARTS", "SPADES", reversedRuleset)
        )

        // Climbing (President) reverseRankOrder
        val president = registry.getPreset("president")!!
        val revPres = president.defaultRuleset.withHouseRule("reverseRankOrder", "true")
        assertTrue(
            SheddingClimbingEngine.climbingRankOrder(twoOfHearts, revPres, revolution = false) <
                SheddingClimbingEngine.climbingRankOrder(testCard(3, "HEARTS", 3, "3H"), revPres, revolution = false)
        )

        // War reverseRankOrder: 2 beats Ace (and under normal ranks the same cards give Seat 1 the battle)
        val warPreset = registry.getPreset("war-battle")!!
        fun warFlip(ruleset: com.cardgames.core.model.Ruleset) = WarSubEngine.flipNext(
            WarSubEngine.createDeal(
                ruleset = ruleset,
                seatCount = 2,
                shuffledCards = listOf(
                    twoOfHearts, aceOfHearts,
                    testCard(4, "CLUBS", 3, "3C"),
                    testCard(5, "DIAMONDS", 4, "4D")
                )
            ),
            0
        )
        val afterFlip = warFlip(warPreset.defaultRuleset.withHouseRule("reverseRankOrder", "true"))
        assertTrue(
            "Seat 0 with 2♥ should beat Seat 1 with A♥ under Reverse Rank Order",
            afterFlip.stacks.getValue(0).size > afterFlip.stacks.getValue(1).size
        )
        val normalFlip = warFlip(warPreset.defaultRuleset.withHouseRule("reverseRankOrder", "false"))
        assertTrue(
            "Seat 1 with A♥ should beat Seat 0 with 2♥ under normal ranks",
            normalFlip.stacks.getValue(1).size > normalFlip.stacks.getValue(0).size
        )
    }

    @Test
    fun multiDeckAndSwappedDeckSimulatedDealsCompleteCleanly() {
        val scenarios = listOf(
            Triple("spades", DeckSystemIds.FIVE_SUIT_65, 2),
            Triple("hearts", DeckSystemIds.STRIPPED_36, 2),
            Triple("texas-holdem", DeckSystemIds.FIVE_SUIT_65, 2),
            Triple("crazy-eights", DeckSystemIds.FIVE_SUIT_65, 3),
            Triple("gin-rummy", DeckSystemIds.FRENCH_54_JOKERS, 2),
            Triple("sevens", DeckSystemIds.LATIN_40, 1)
        )
        for ((presetId, deckId, copies) in scenarios) {
            val preset = registry.getPreset(presetId)!!
            val seatCount = preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
            val seats = (0 until seatCount).map { s ->
                Seat(seatIndex = s, peerId = "ai-$s", displayName = "AI ${s + 1}", isAi = true, aiDifficultyTier = 6, aiRunnerPeerId = "local")
            }
            val customRuleset = preset.defaultRuleset.copy(
                deckSystemId = deckId,
                deckCopiesOverride = copies
            ).withHouseRule("reverseRankOrder", (copies == 2).toString())

            val controller = TableMatchController(
                matchId = "adv-$presetId-$copies",
                preset = preset,
                ruleset = customRuleset,
                playMode = PlayMode.SOLO_AI,
                seats = seats,
                rng = Random(42 + copies)
            )
            val packSize = DeckSystems.get(deckId).singlePackSize
            assertTrue("$presetId must deal from at least $copies $deckId packs", controller.lastDealDeckCopies >= copies)
            assertEquals(
                "$presetId must deal from ${controller.lastDealDeckCopies} whole $deckId packs",
                packSize * controller.lastDealDeckCopies,
                controller.lastDealDeckSize
            )
            if (presetId == "spades") assertEquals("Two 65-card five-suit packs", 130, controller.lastDealDeckSize)
            var guard = 0
            while (!controller.snapshot().dealComplete && guard++ < 500) {
                assertTrue(
                    "AI stalled on $presetId with deck=$deckId copies=$copies at step $guard",
                    controller.stepAiTurnIfNeeded()
                )
            }
            assertTrue(
                "Expected deal completion for $presetId (deck=$deckId, copies=$copies) within 500 steps",
                controller.snapshot().dealComplete
            )
            assertFalse(controller.snapshot().lastDealSummary?.headline.isNullOrBlank())
        }
    }
}
