package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.ui.AppStrings
import com.cardgames.app.ui.AppStringsCatalog
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.ConnectionBucket
import com.cardgames.core.multiplayer.ConnectionKind
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * App-layer localization regression tests covering AppStrings format safety, Hindi argument order,
 * P1 terminology fixes, zero unused AppStrings properties, and AppViewModel locale syncing.
 */
class AppLocalizationAuditTest {

    @Test
    fun allFourteenAppStringsLocalesFormatCleanlyAndHindiArgumentOrderIsCorrect() {
        val specRegex = Regex("%(?:\\d+\\$)?[sd]")

        // P0-1 regression: Hindi "showingGamesFormat" must place total (310) before shown (12)
        val hiShowing = GameplayLocalization.formatPattern(
            AppStringsCatalog.forLocale("hi").showingGamesFormat,
            "hi",
            12,
            310
        )
        assertEquals("310 में से 12 खेल दिख रहे हैं", hiShowing)

        for (loc in CatalogLocalizationRegistry.supportedLocales) {
            val lang = loc.code
            val javaLocale = java.util.Locale.forLanguageTag(loc.bcp47Tag)
            val s = AppStringsCatalog.forLocale(lang)
            val n310 = String.format(javaLocale, "%d", 310)
            val n12 = String.format(javaLocale, "%d", 12)
            val n48 = String.format(javaLocale, "%d", 48)

            val search = GameplayLocalization.formatPattern(s.searchPlaceholder, lang, 310)
            assertTrue("$lang searchPlaceholder missing count $n310: $search", search.contains(n310))
            assertFalse("$lang searchPlaceholder left raw specifier: $search", specRegex.containsMatchIn(search))

            val showing = GameplayLocalization.formatPattern(s.showingGamesFormat, lang, 12, 310)
            assertTrue("$lang showingGamesFormat missing $n12: $showing", showing.contains(n12))
            assertTrue("$lang showingGamesFormat missing $n310: $showing", showing.contains(n310))
            assertFalse("$lang showingGamesFormat left raw specifier: $showing", specRegex.containsMatchIn(showing))

            val seeAll = GameplayLocalization.formatPattern(s.seeAllFormat, lang, 48)
            assertTrue("$lang seeAllFormat missing $n48: $seeAll", seeAll.contains(n48))
            assertFalse("$lang seeAllFormat left raw specifier: $seeAll", specRegex.containsMatchIn(seeAll))

            val welcome = GameplayLocalization.formatPattern(s.welcomeBackFormat, lang, "Alex")
            assertTrue("$lang welcomeBackFormat missing name: $welcome", welcome.contains("Alex"))
            assertFalse("$lang welcomeBackFormat left raw specifier: $welcome", specRegex.containsMatchIn(welcome))

            val hostedBy = GameplayLocalization.formatPattern(s.hostedByFormat, lang, "Sam")
            assertTrue("$lang hostedByFormat missing host: $hostedBy", hostedBy.contains("Sam"))
            assertFalse("$lang hostedByFormat left raw specifier: $hostedBy", specRegex.containsMatchIn(hostedBy))
        }
    }

    @Test
    fun allAuditedP1AppStringsTerminologyFixesHold() {
        val ar = AppStringsCatalog.forLocale("ar")
        assertNotEquals("التسجيل", ar.scoringLabel)
        assertNotEquals("ضد الذكاء", ar.playVsAi)

        val yue = AppStringsCatalog.forLocale("yue")
        assertNotEquals("清枱成功", yue.tableClear)
        assertNotEquals("開局", yue.navPlay)
        val yueAllValues = AppStrings::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { f -> f.isAccessible = true; f.get(yue) as String }
        assertTrue("Cantonese should consistently use 枱 rather than 檯", yueAllValues.none { it.contains("檯") })

        val hi = AppStringsCatalog.forLocale("hi")
        assertNotEquals("घरेलू नियम", hi.houseRules)
        val hiAllValues = AppStrings::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { f -> f.isAccessible = true; f.get(hi) as String }
        assertTrue("Hindi should consistently use टेबल rather than मेज़", hiAllValues.none { it.contains("मेज़") })

        val tl = AppStringsCatalog.forLocale("tl")
        assertFalse("tl highContrastMode must be translated", tl.highContrastMode.startsWith("High Contrast"))
        assertFalse("tl catTrickTaking must not be bare English", tl.catTrickTaking == "Trick-Taking")
        assertFalse("tl listPublicly must not leave Public Lobbies in English", tl.listPublicly.contains("Public Lobbies"))
        assertNotEquals("Mga Patakaran sa Bahay", tl.houseRules)

        val ja = AppStringsCatalog.forLocale("ja")
        assertNotEquals("視差効果を減らす", ja.reduceMotion)
        assertNotEquals("近く", ja.nearbyOffline)

        val ko = AppStringsCatalog.forLocale("ko")
        assertNotEquals("게임 패밀리", ko.gameFamilies)

        val zh = AppStringsCatalog.forLocale("zh")
        assertNotEquals("开始", zh.navPlay)
        assertTrue("zh shedding category should use 清牌", zh.catCribbageFishingShedding.contains("清牌"))

        val uk = AppStringsCatalog.forLocale("uk")
        assertNotEquals("Стіл очищено", uk.tableClear)
        assertEquals("Глосарій", uk.glossary)

        val fr = AppStringsCatalog.forLocale("fr")
        assertTrue("fr colorblindSuits should mention daltonisme", fr.colorblindSuits.contains("daltonisme", ignoreCase = true))
        assertNotEquals("Code salle", fr.joinCode)

        val de = AppStringsCatalog.forLocale("de")
        assertNotEquals("Code", de.joinCode)

        val es = AppStringsCatalog.forLocale("es")
        assertNotEquals(es.joinTable, es.joinCode)
        val pt = AppStringsCatalog.forLocale("pt")
        assertNotEquals(pt.joinTable, pt.joinCode)
    }

    @Test
    fun everyAppStringsFieldIsNonBlankInAllLocalesAndWiredIntoAppUi() {
        val stringFields = AppStrings::class.java.declaredFields
            .filter { it.type == String::class.java && !it.isSynthetic }
        assertTrue("Expected at least 100 AppStrings fields", stringFields.size >= 100)

        for (loc in CatalogLocalizationRegistry.supportedLocales) {
            val bundle = AppStringsCatalog.forLocale(loc.code)
            for (field in stringFields) {
                field.isAccessible = true
                val value = field.get(bundle) as String
                assertTrue("Blank AppStrings.${field.name} in ${loc.code}", value.isNotBlank())
            }
        }

        // Verify zero dead/unwired AppStrings fields in app/src/main/kotlin
        val srcRoot = listOf(File("src/main/kotlin"), File("app/src/main/kotlin")).firstOrNull { it.isDirectory }
        if (srcRoot != null) {
            val combinedSource = srcRoot.walkTopDown()
                .filter { it.isFile && it.extension == "kt" && it.name != "AppLocalization.kt" }
                .joinToString("\n") { it.readText(Charsets.UTF_8) }
            val unused = stringFields.map { it.name }.filter { name -> !combinedSource.contains(".$name") }
            assertTrue("Unused AppStrings fields found: $unused", unused.isEmpty())
        }
    }

    /** An unknown key would show the key itself on screen, and an unused one would be translated for nothing. */
    @Test
    fun appLabelsUsedInTheAppAndInTheCatalogAreTheSame() {
        val srcRoot = listOf(File("src/main/kotlin"), File("app/src/main/kotlin")).first { it.isDirectory }
        val source = srcRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .joinToString("\n") { it.readText(Charsets.UTF_8) }
        val labels = GameplayLocalization.loadedSections("en").getValue("app").keys
        val quoted = Regex("GameplayLocalization\\.app\\(\\s*\"([A-Za-z0-9_]+)\"").findAll(source).map { it.groupValues[1] }.toSet()
        assertEquals("Labels missing from the catalog", emptySet<String>(), quoted - labels)

        val composed = ConnectionKind.entries.map { "connection_${it.name}" } +
            ConnectionBucket.entries.map { "connectionGroup_${it.name}" } + listOf("wifi", "wifiAndBluetooth")
        assertEquals("Labels missing from the catalog", emptyList<String>(), composed.filterNot { it in labels })
        assertEquals("Unused labels", emptySet<String>(), labels - quoted - composed.toSet())
    }

    @Test
    fun appViewModelSyncsEffectiveLocaleIntoControllerAndLocalizesJoinErrors() {
        val tmpDir = Files.createTempDirectory("mcg_app_loc_vm_test").toFile()
        try {
            val vm = AppViewModel(repository = LocalPersistenceRepository(tmpDir))
            vm.setLanguageTag("ja")
            assertEquals("ja", vm.uiState.value.effectiveLocale.code)

            // Invalid invite URI submitted via join dialog surfaces localized Japanese error
            vm.updateJoinInput("mcg://join?room=BAD")
            assertFalse(vm.submitJoinDialog())
            val jaErr = vm.uiState.value.joinError
            assertNotNull(jaErr)
            assertNotEquals(GameplayLocalization.ui("invalidInviteError", "en"), jaErr)
            assertEquals(GameplayLocalization.ui("invalidInviteError", "ja"), jaErr)

            // Short code surfaces localized Japanese join prompt
            vm.updateJoinInput("AB")
            assertFalse(vm.submitJoinDialog())
            assertEquals(AppStringsCatalog.forLocale("ja").joinPrompt, vm.uiState.value.joinError)

            // Starting a match syncs active locale onto controller and propagates dynamic locale changes
            val spades = requireNotNull(vm.registry.getPreset("spades"))
            val seats = listOf(
                Seat(0, vm.uiState.value.profile.publicKeyHex, "You", isAi = false),
                Seat(1, "ai-1", "AI 2", isAi = true),
                Seat(2, "ai-2", "AI 3", isAi = true),
                Seat(3, "ai-3", "AI 4", isAi = true)
            )
            vm.startMatch(spades, spades.defaultRuleset, PlayMode.SOLO_AI, seats)
            val active = vm.uiState.value.screen as AppScreen.ActiveTable
            assertEquals("ja", active.controller.localeTag)

            vm.setLanguageTag("ar")
            assertEquals("ar", active.controller.localeTag)
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
