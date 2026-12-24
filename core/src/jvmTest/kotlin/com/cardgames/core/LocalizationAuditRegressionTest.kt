package com.cardgames.core

import com.cardgames.core.catalog.*
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * Comprehensive regression suite guarding every defect uncovered in the deep
 * 14-locale contextual translation audit:
 *  - House-rule bundle completeness, zero dead keys, and non-English distinctness
 *  - GameplayLocalization bundle key parity, format-specifier safety, BiDi isolates, discovery statuses
 *  - Catalog & Glossary facet parity and factual card-game rule accuracy
 *  - Live TableMatchController & GameTimeEstimator localization across families & locales
 */
class LocalizationAuditRegressionTest {

    private val registry = DefaultFamilyRegistry.create()
    private val allLocales = CatalogLocalizationRegistry.supportedLocales
    private val nonEnglishLocales = allLocales.filter { it.code != "en" }
    private val capsUnderscoreRegex = Regex("^[A-Z0-9]+_[A-Z0-9_]+$")

    @Suppress("UNCHECKED_CAST")
    @Test
    fun allThirteenNonEnglishHouseRuleBundlesHaveCompleteCoverageAndZeroDeadKeys() {
        val allSpecsByKey = linkedMapOf<String, HouseRuleSpec>()
        for (family in registry.allFamilies()) {
            for (spec in family.familyHouseRuleSpecs) {
                allSpecsByKey.putIfAbsent(spec.key, spec)
            }
        }
        for (preset in registry.allPresets()) {
            for (spec in preset.houseRuleSpecs) {
                allSpecsByKey.putIfAbsent(spec.key, spec)
            }
        }
        val allSpecs = allSpecsByKey.values.toList()
        val expectedRuleKeys = allSpecsByKey.keys
        val expectedGroupIds = HouseRuleGrouper.group(allSpecs).map { it.id }.toSet()
        val namedToggleKeys = HouseRuleGrouper.group(allSpecs)
            .filter { it.useNamedToggleButtons && it.specs.all { s -> HouseRuleGrouper.isBooleanSpec(s) } }
            .flatMap { g -> g.specs.map { it.key } }
            .toSet()

        assertTrue("Expected at least 50 distinct house rule specs", expectedRuleKeys.size >= 50)
        assertTrue("Expected at least 7 house rule groups", expectedGroupIds.size >= 7)

        val obsoleteRankingKeys = setOf(
            "ACE_TO_FIVE_LOWBALL",
            "DEUCE_TO_SEVEN_LOWBALL",
            "HI_LO_EIGHT_OR_BETTER",
            "TEEN_PATTI"
        )

        val rankingSpec = requireNotNull(allSpecsByKey["rankingSystem"])
        val bankruptcySpec = requireNotNull(allSpecsByKey["bankruptcyMode"])

        for (loc in nonEnglishLocales) {
            val lang = loc.code
            val root = requireNotNull(
                CatalogLocalizationRegistry.loadJsonObjectResource("catalog/i18n/houserules/$lang.json")
            ) { "Missing houserules/$lang.json" }

            val titles = (root["titles"] as? Map<String, Any?>).orEmpty()
            val descriptions = (root["descriptions"] as? Map<String, Any?>).orEmpty()
            val optionLabels = (root["optionLabels"] as? Map<String, Any?>).orEmpty()
            val explanations = (root["explanations"] as? Map<String, Any?>).orEmpty()
            val groupTitles = (root["groupTitles"] as? Map<String, Any?>).orEmpty()
            val groupSubtitles = (root["groupSubtitles"] as? Map<String, Any?>).orEmpty()
            val shortLabels = (root["shortLabels"] as? Map<String, Any?>).orEmpty()

            // Exact 100% coverage & zero dead keys on titles and descriptions
            assertEquals("Dead/missing titles in houserules/$lang.json", expectedRuleKeys, titles.keys)
            assertEquals("Dead/missing descriptions in houserules/$lang.json", expectedRuleKeys, descriptions.keys)
            assertTrue("Missing groupTitles in $lang", groupTitles.keys.containsAll(expectedGroupIds))
            assertTrue("Missing groupSubtitles in $lang", groupSubtitles.keys.containsAll(expectedGroupIds))
            assertTrue("Missing shortLabels in $lang", shortLabels.keys.containsAll(namedToggleKeys))

            // Zero obsolete PokerRankingSystem alias keys in JSON
            for (obsolete in obsoleteRankingKeys) {
                assertFalse("Dead key $obsolete in $lang optionLabels", optionLabels.containsKey(obsolete))
                val rankExpl = (explanations["rankingSystem"] as? Map<String, Any?>).orEmpty()
                assertFalse("Dead key $obsolete in $lang explanations.rankingSystem", rankExpl.containsKey(obsolete))
            }

            // Every spec title, description, option label, and explanation must be non-blank & distinct from English
            for (spec in allSpecs) {
                val locTitle = HouseRuleFormatter.formatRuleTitle(spec, lang)
                val locDesc = HouseRuleFormatter.formatRuleDescription(spec, lang)
                assertTrue("Blank title for $lang.${spec.key}", locTitle.isNotBlank())
                assertTrue("Blank description for $lang.${spec.key}", locDesc.isNotBlank())
                assertNotEquals("English fallback leaked for description $lang.${spec.key}", spec.description, locDesc)

                for (rawVal in spec.allowedValues) {
                    val label = HouseRuleFormatter.formatOptionLabel(spec, rawVal, lang)
                    assertTrue("Blank option label for $lang.${spec.key}=$rawVal", label.isNotBlank())
                    assertFalse(
                        "Raw CAPS_WITH_UNDERSCORE leaked in $lang for ${spec.key}=$rawVal -> '$label'",
                        capsUnderscoreRegex.matches(label) || label.contains('_')
                    )
                    val enExpl = HouseRuleFormatter.explainSelection(spec, rawVal, "en")
                    val locExpl = HouseRuleFormatter.explainSelection(spec, rawVal, lang)
                    assertTrue("Blank explanation for $lang.${spec.key}=$rawVal", locExpl.isNotBlank())
                    assertNotEquals(
                        "Silent English fallback on explanation for $lang.${spec.key}=$rawVal",
                        enExpl,
                        locExpl
                    )
                }
            }

            // Explicitly check every PokerRankingSystem & bankruptcyMode option resolves in this locale
            for (rankVal in rankingSpec.allowedValues) {
                assertNotEquals(
                    "rankingSystem=$rankVal fell back to English in $lang",
                    HouseRuleFormatter.explainSelection(rankingSpec, rankVal, "en"),
                    HouseRuleFormatter.explainSelection(rankingSpec, rankVal, lang)
                )
            }
            for (bankVal in bankruptcySpec.allowedValues) {
                assertNotEquals(
                    "bankruptcyMode=$bankVal fell back to English in $lang",
                    HouseRuleFormatter.formatOptionLabel(bankruptcySpec, bankVal, "en"),
                    HouseRuleFormatter.formatOptionLabel(bankruptcySpec, bankVal, lang)
                )
            }
        }

        // Targeted P0/P1 house-rule terminology regression assertions
        val jaHiLo = HouseRuleFormatter.formatOptionLabel(rankingSpec, "HI_LO_8_OR_BETTER", "ja")
        assertTrue("ja HI_LO_8_OR_BETTER must say 8以下, got: $jaHiLo", jaHiLo.contains("8以下"))
        assertFalse("ja HI_LO_8_OR_BETTER must NOT say 8以上, got: $jaHiLo", jaHiLo.contains("8以上"))

        val bettingSpec = requireNotNull(allSpecsByKey["bettingLimit"])
        val arPotLimit = HouseRuleFormatter.formatOptionLabel(bettingSpec, "POT_LIMIT", "ar")
        assertTrue("ar POT_LIMIT must use الوعاء, got: $arPotLimit", arPotLimit.contains("الوعاء"))
        assertFalse("ar POT_LIMIT must NOT confuse pot with الرصيد, got: $arPotLimit", arPotLimit.contains("الرصيد"))

        val scopaSpec = requireNotNull(allSpecsByKey["scopaSweepBonus"])
        assertFalse(HouseRuleFormatter.formatOptionLabel(scopaSpec, "2", "ar").contains("+2 نقطتان"))
        assertTrue(HouseRuleFormatter.formatOptionLabel(scopaSpec, "2", "uk").contains("очка"))

        val snapSpec = requireNotNull(allSpecsByKey["snapDiscardEnabled"])
        assertFalse("fr snapDiscardEnabled must not say Capture", HouseRuleFormatter.formatRuleTitle(snapSpec, "fr").contains("Capture", ignoreCase = true))
        val deucesSpec = requireNotNull(allSpecsByKey["deucesWild"])
        assertNotEquals("2 jokers", HouseRuleFormatter.formatRuleTitle(deucesSpec, "fr"))

        val warSpec = requireNotNull(allSpecsByKey["warFaceDownCount"])
        assertFalse("de warFaceDownCount must not say Stich", HouseRuleFormatter.formatRuleTitle(warSpec, "de").contains("Stich"))
        val marriageSpec = requireNotNull(allSpecsByKey["slapMarriage"])
        assertTrue("de slapMarriage must use Hochzeit", HouseRuleFormatter.formatRuleTitle(marriageSpec, "de").contains("Hochzeit"))
        val knockSpec = requireNotNull(allSpecsByKey["knockThreshold"])
        assertFalse("de knockThreshold must not use Totholz", HouseRuleFormatter.formatOptionLabel(knockSpec, "5", "de").contains("Totholz"))

        val slapDoublesSpec = requireNotNull(allSpecsByKey["slapDoubles"])
        assertFalse("hi slapDoubles must not use थप्पड़", HouseRuleFormatter.formatRuleTitle(slapDoublesSpec, "hi").contains("थप्पड़"))
        assertFalse("uk slapDoubles must not use Хлопок", HouseRuleFormatter.formatRuleTitle(slapDoublesSpec, "uk").contains("Хлопок", ignoreCase = true))

        val bjPayoutSpec = requireNotNull(allSpecsByKey["blackjackPayout"])
        assertFalse("hi blackjackPayout must not use स्वाभाविक", HouseRuleFormatter.explainSelection(bjPayoutSpec, "3:2", "hi").contains("स्वाभाविक"))

        val falseSlapSpec = requireNotNull(allSpecsByKey["falseSlapBurn"])
        assertFalse("ko falseSlapBurn must not use 소각", HouseRuleFormatter.formatOptionLabel(falseSlapSpec, "1", "ko").contains("소각"))

        val claimSpec = requireNotNull(allSpecsByKey["maxCardsPerClaim"])
        assertFalse("tl maxCardsPerClaim must not use Taya", HouseRuleFormatter.formatRuleTitle(claimSpec, "tl").contains("Taya"))
        assertNotEquals("Bukas", HouseRuleFormatter.formatOptionLabel(slapDoublesSpec, "true", "tl"))
        assertNotEquals("Sarado", HouseRuleFormatter.formatOptionLabel(slapDoublesSpec, "false", "tl"))
        assertFalse("tl BADUGI must not say pinakamataas", HouseRuleFormatter.explainSelection(rankingSpec, "BADUGI", "tl").contains("pinakamataas"))

        val runTwiceSpec = requireNotNull(allSpecsByKey["runItTwice"])
        assertFalse("es runItTwice must not use Correr dos veces", HouseRuleFormatter.formatRuleTitle(runTwiceSpec, "es").contains("Correr dos veces"))
    }

    @Test
    fun allFourteenGameplayLocalizationBundlesHaveFullKeyParityAndValidFormatSpecifiers() {
        val enSections = GameplayLocalization.loadedSections("en")
        assertEquals("Expected 22 gameplay sections", 22, enSections.size)
        val specRegex = Regex("%(?:(\\d+)\\$)?([sd])")

        // Argument contract of a pattern: position -> type, allowing translators to reorder with %n$
        fun argTypes(pattern: String): Map<Int, String> {
            val types = linkedMapOf<Int, String>()
            var nextPos = 1
            for (m in specRegex.findAll(pattern)) {
                val pos = m.groupValues[1].toIntOrNull() ?: nextPos++
                types[pos] = m.groupValues[2]
            }
            return types
        }

        for (loc in allLocales) {
            val lang = loc.code
            // loadedSections falls back to English when a locale file is missing; require the real resource.
            assertNotNull(
                "Missing catalog/i18n/gameplay/$lang.json",
                CatalogLocalizationRegistry.loadJsonObjectResource("catalog/i18n/gameplay/$lang.json")
            )
            val sections = GameplayLocalization.loadedSections(lang)
            assertEquals("Section mismatch in gameplay/$lang.json", enSections.keys, sections.keys)
            for ((sectionName, enMap) in enSections) {
                val locMap = requireNotNull(sections[sectionName])
                assertEquals("Key mismatch in gameplay/$lang.json:$sectionName", enMap.keys, locMap.keys)
                for ((key, enValue) in enMap) {
                    val value = requireNotNull(locMap[key])
                    assertTrue("Blank value at gameplay/$lang.json:$sectionName.$key", value.isNotBlank())

                    // The translation must take exactly the English arguments (same positions & types),
                    // and format cleanly with the arguments the English caller supplies.
                    val enTypes = argTypes(enValue)
                    assertEquals(
                        "Argument contract mismatch in gameplay/$lang.json:$sectionName.$key ('$value' vs English '$enValue')",
                        enTypes,
                        argTypes(value)
                    )
                    if (enTypes.isNotEmpty()) {
                        val maxPos = enTypes.keys.maxOrNull() ?: 0
                        val args = Array<Any>(maxPos) { idx ->
                            if (enTypes[idx + 1] == "d") 7 else "Sample"
                        }
                        val formatted = GameplayLocalization.format(sectionName, key, lang, *args)
                        assertFalse(
                            "Unresolved % specifier in $lang:$sectionName.$key -> '$formatted'",
                            specRegex.containsMatchIn(formatted)
                        )
                        val portable = com.cardgames.core.platform.MiniFormat.format(value, args)
                        assertFalse(
                            "Unresolved % specifier via MiniFormat in $lang:$sectionName.$key -> '$portable'",
                            specRegex.containsMatchIn(portable)
                        )
                    } else {
                        val portable = com.cardgames.core.platform.MiniFormat.format(value, emptyArray())
                        assertFalse(
                            "Unexpected % specifier via MiniFormat in $lang:$sectionName.$key -> '$portable'",
                            specRegex.containsMatchIn(portable)
                        )
                    }
                }
            }
        }

        // BiDi isolates apply only to RTL locales
        assertEquals("\u2066Q♠\u2069", GameplayLocalization.bidiIsolateLtr("Q♠", "ar"))
        assertEquals("Q♠", GameplayLocalization.bidiIsolateLtr("Q♠", "en"))

        // Discovery transport statuses translate cleanly across non-English locales
        for (lang in listOf("es", "fr", "de", "ja", "ar", "hi", "uk")) {
            assertNotEquals("Ready", GameplayLocalization.discoveryStatus("Ready", false, "Scanning", lang))
            assertNotEquals("Scanning Wi-Fi...", GameplayLocalization.discoveryStatus("Scanning Wi-Fi...", true, "Scanning", lang))
            assertNotEquals("3 open", GameplayLocalization.discoveryStatus("3 open", false, "Scanning", lang))
        }
    }

    @Test
    fun allFourteenCatalogAndGlossaryBundlesFixEveryAuditedFactualDefect() {
        val requiredFacets = setOf(
            CatalogFacets.DIFFICULTY,
            CatalogFacets.SESSION_LENGTH,
            CatalogFacets.PLAYER_COUNT,
            CatalogFacets.REGION,
            CatalogFacets.MIN_AGE
        )
        for (loc in allLocales) {
            val lang = loc.code
            val bundle = CatalogLocalizationRegistry.loadBundle(lang)
            assertEquals("Loaded wrong locale bundle for $lang", lang, bundle.locale)
            assertTrue("Missing facet maps in catalog/i18n/$lang.json", bundle.facets.keys.containsAll(requiredFacets))

            // Read directly from bundle.facets (before resolveFacetValue's English fallback applies)
            val sessionFacet = requireNotNull(bundle.facets[CatalogFacets.SESSION_LENGTH]) {
                "Missing sessionLength facet map in catalog/i18n/$lang.json"
            }
            val sessionLabels = EstimatedDuration.entries.map { entry ->
                val raw = sessionFacet[entry.label]
                assertTrue(
                    "Missing or blank sessionLength label '${entry.label}' in catalog/i18n/$lang.json",
                    !raw.isNullOrBlank()
                )
                raw!!
            }
            assertEquals("Duplicate sessionLength facet labels in $lang: $sessionLabels", sessionLabels.size, sessionLabels.toSet().size)

            val minAgeFacet = requireNotNull(bundle.facets[CatalogFacets.MIN_AGE]) {
                "Missing minAge facet map in catalog/i18n/$lang.json"
            }
            for (age in SuggestedMinAge.orderedLabels) {
                val raw = minAgeFacet[age]
                assertTrue("Missing or blank minAge '$age' in catalog/i18n/$lang.json", !raw.isNullOrBlank())
            }
        }

        // P0/P1 factual catalog & glossary checks
        val tlPusoy = requireNotNull(CatalogLocalizationRegistry.resolvePreset("pusoy-dos", "tl"))
        assertTrue("tl pusoy-dos must cite 2♦", tlPusoy.funFact.contains("2♦"))
        assertFalse("tl pusoy-dos must NOT cite 2♠", tlPusoy.funFact.contains("2♠"))

        val yueMahjong = requireNotNull(CatalogLocalizationRegistry.resolvePreset("mahjong-card-rummy", "yue"))
        assertTrue("yue mahjong-card-rummy must cite 136-card deck", yueMahjong.summary.contains("136") || yueMahjong.funFact.contains("136"))
        assertFalse("yue mahjong-card-rummy must not say 一副普通啤牌", yueMahjong.funFact.contains("一副普通啤牌"))

        val yueBigTwo = requireNotNull(CatalogLocalizationRegistry.resolvePreset("big-two", "yue"))
        assertTrue("yue big-two must cite 葵扇2", yueBigTwo.funFact.contains("葵扇2"))
        assertFalse("yue big-two must not call 2 a trump (王牌)", yueBigTwo.funFact.contains("王牌"))

        val enAceTen = requireNotNull(CardGameGlossary.getById("ace-ten", "en"))
        assertTrue("en ace-ten glossary must clarify Briscola uses 3", enAceTen.example.contains("Briscola") && enAceTen.example.contains("3"))

        val briscolaSpec = requireNotNull(registry.getPreset("briscola")).houseRuleSpecs.first { it.key == "aceTenPointOrder" }
        assertTrue("aceTenPointOrder description must mention Ten and Three", briscolaSpec.description.contains("Ten") && briscolaSpec.description.contains("Three"))

        val zhStraddle = requireNotNull(CardGameGlossary.getById("straddle", "zh"))
        assertFalse("zh straddle must not say 翻倍筹码深度", zhStraddle.example.contains("翻倍筹码深度"))

        val arScopa = requireNotNull(CardGameGlossary.getById("sweep-scopa", "ar"))
        assertTrue("ar sweep-scopa must spell سكوبا", arScopa.term.contains("سكوبا"))
        assertFalse("ar sweep-scopa must not spell سكويا", arScopa.term.contains("سكويا"))
        val arRev = requireNotNull(CardGameGlossary.getById("revolution", "ar"))
        assertFalse("ar revolution must not use nominative الاثنان", arRev.example.contains("الاثنان"))

        val frShowdown = requireNotNull(CardGameGlossary.getById("showdown", "fr"))
        assertTrue("fr showdown must use se coucher", frShowdown.example.contains("se couche"))
        val frDeadwood = requireNotNull(CardGameGlossary.getById("deadwood", "fr"))
        assertFalse("fr deadwood must not say Bois mort", frDeadwood.term.contains("Bois mort"))
        val frSpades = requireNotNull(CatalogLocalizationRegistry.resolvePreset("spades", "fr"))
        assertFalse("fr spades must not use feminine la Pique", frSpades.summary.contains("la Pique") || frSpades.funFact.contains("la Pique"))

        val deShed = requireNotNull(CardGameGlossary.getById("shedding-climbing", "de"))
        assertFalse("de glossary must not contain vulgar slang", deShed.definition.contains("Arschloch"))
        val deDeadwood = requireNotNull(CardGameGlossary.getById("deadwood", "de"))
        assertFalse("de deadwood must not say Totholz", deDeadwood.term.contains("Totholz"))

        val jaHearts = requireNotNull(CatalogLocalizationRegistry.resolvePreset("hearts", "ja"))
        assertFalse("ja hearts must not call penalty 減点", jaHearts.funFact.contains("減点"))
        val koHearts = requireNotNull(CatalogLocalizationRegistry.resolvePreset("hearts", "ko"))
        assertFalse("ko hearts must not call penalty 감점", koHearts.funFact.contains("감점"))

        val ptGin = requireNotNull(CatalogLocalizationRegistry.resolvePreset("gin-rummy", "pt"))
        assertTrue("pt gin-rummy must use pontos soltos", ptGin.summary.contains("pontos soltos"))
        assertFalse("pt gin-rummy must not confuse deadwood with descarte", ptGin.summary.contains("descarte"))
    }

    @Test
    fun liveTableMatchControllerAndGameTimeEstimatorLocalizeAcrossLocales() {
        val sampleGames = listOf("spades", "texas-holdem", "blackjack", "gin-rummy", "crazy-eights", "scopa", "cribbage")
        val checkLocales = listOf("es", "fr", "de", "ja", "ar", "hi", "uk", "yue")

        for (presetId in sampleGames) {
            val preset = requireNotNull(registry.getPreset(presetId))
            val seatCount = preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
            val seats = (0 until seatCount).map { idx ->
                Seat(idx, if (idx == 0) "h-0" else "ai-$idx", if (idx == 0) "Alice" else "Bot $idx", isAi = idx != 0)
            }
            val controller = TableMatchController(
                matchId = "loc-$presetId",
                preset = preset,
                ruleset = preset.defaultRuleset,
                playMode = PlayMode.SOLO_AI,
                seats = seats,
                rng = Random(42)
            )
            // Advance until human seat 0 has a turn or initial snapshot is ready
            controller.stepAllPendingAiTurns()

            val enSnap = controller.snapshot(defaultViewerSeat = 0, localeTag = "en")
            assertTrue("Blank English banner for $presetId", enSnap.statusBanner.isNotBlank())

            for (lang in checkLocales) {
                val locSnap = controller.snapshot(defaultViewerSeat = 0, localeTag = lang)
                assertTrue("Blank $lang banner for $presetId", locSnap.statusBanner.isNotBlank())
                assertNotEquals("Unlocalized banner for $presetId in $lang", enSnap.statusBanner, locSnap.statusBanner)
                for (action in locSnap.actionButtons) {
                    assertTrue("Blank action label in $lang for $presetId", action.label.isNotBlank())
                    assertFalse(
                        "Raw CAPS_WITH_UNDERSCORE in action label for $presetId ($lang): ${action.label}",
                        capsUnderscoreRegex.matches(action.label)
                    )
                }
                assertEquals(
                    "Localization must keep the same actions for $presetId in $lang",
                    enSnap.actionButtons.map { it.id },
                    locSnap.actionButtons.map { it.id }
                )
                if (enSnap.actionButtons.isNotEmpty()) {
                    assertNotEquals(
                        "Action labels did not localize for $presetId in $lang",
                        enSnap.actionButtons.map { it.label },
                        locSnap.actionButtons.map { it.label }
                    )
                }
            }
        }

        // Dynamic time estimator localizes range, deltaSummary, and adjustment factors
        val spades = requireNotNull(registry.getPreset("spades"))
        val modified = spades.defaultRuleset.copy(deckCopiesOverride = 2)
        val enEst = GameTimeEstimator.estimate(spades, modified, seatCount = 4, localeTag = "en")
        for (loc in nonEnglishLocales) {
            val lang = loc.code
            val est = GameTimeEstimator.estimate(spades, modified, seatCount = 4, localeTag = lang)
            assertTrue("Expected adjusted estimate in $lang", est.isAdjusted)
            assertTrue("Blank formattedRange in $lang", est.formattedRange(lang).isNotBlank())
            assertNotNull("Missing deltaSummary in $lang", est.deltaSummary(lang))
            assertTrue("Missing factors in $lang", est.factors.isNotEmpty())
            assertNotEquals("Factors stayed in English for $lang", enEst.factors, est.factors)
        }
    }
}
