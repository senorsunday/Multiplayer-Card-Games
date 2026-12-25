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
            .joinToString("\n") { it.readText(Charsets.UTF_8) } +
            sources("core/src/commonMain/kotlin/com/cardgames/core/protocol") // the message sent with a turn
        val labels = GameplayLocalization.loadedSections("en").getValue("app").keys
        val quoted = Regex("GameplayLocalization\\.app\\(\\s*\"([A-Za-z0-9_]+)\"").findAll(source).map { it.groupValues[1] }.toSet()
        assertEquals("Labels missing from the catalog", emptySet<String>(), quoted - labels)

        val composed = ConnectionKind.entries.map { "connection_${it.name}" } +
            ConnectionBucket.entries.map { "connectionGroup_${it.name}" } + listOf("wifi", "wifiAndBluetooth")
        assertEquals("Labels missing from the catalog", emptyList<String>(), composed.filterNot { it in labels })
        assertEquals("Unused labels", emptySet<String>(), labels - quoted - composed.toSet())
    }

    private fun sources(vararg dirs: String): String = dirs.joinToString("\n") { dir ->
        listOf(File("../$dir"), File(dir)).first { it.isDirectory }.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .joinToString("\n") { it.readText(Charsets.UTF_8) }
    }

    @Test
    fun webLabelsUsedInTheBrowserVersionAndInTheCatalogAreTheSame() {
        val source = sources("web/src/wasmJsMain/kotlin")
        for (section in listOf("web", "app", "ui", "party")) {
            val labels = GameplayLocalization.loadedSections("en").getValue(section).keys
            val quoted = Regex("GameplayLocalization\\.$section\\(\\s*\"([A-Za-z0-9_]+)\"").findAll(source).map { it.groupValues[1] }.toSet()
            assertEquals("Labels missing from section $section", emptySet<String>(), quoted - labels)
            if (section == "web") assertEquals("Unused labels", emptySet<String>(), labels - quoted)
        }
    }

    @Test
    fun hostPageTextsAreTheOnesInTheCatalog() {
        val page = listOf(File("src/main/assets/web/index.html"), File("app/src/main/assets/web/index.html")).first { it.isFile }.readText(Charsets.UTF_8)
        val used = (Regex("data-(?:text|placeholder)=\"(\\w+)\"").findAll(page) + Regex("\\bt\\('(\\w+)'").findAll(page)).map { it.groupValues[1] }.toSet()
        assertEquals(GameplayLocalization.loadedSections("en").getValue("hostPage").keys, used)
        assertTrue("The host fills its texts in here", page.contains("/*TEXTS*/{}"))
    }

    /** Status lines are translated by their English wording, so changing one in the code must change the catalog too. */
    @Test
    fun statusLinesInTheCodeAndInTheCatalogAreTheSame() {
        val source = sources("app/src/main/kotlin", "web/src/wasmJsMain/kotlin", "core/src/commonMain/kotlin/com/cardgames/core/multiplayer")
            .replace(Regex("\"\\s*\\+\\s*\""), "") // a line split over several strings
            .replace("\\\"", "\"")
        // Tables write their popups, notes and refused moves in English too.
        val tables = sources("core/src/commonMain/kotlin/com/cardgames/core/engine", "core/src/commonMain/kotlin/com/cardgames/core/families")
        val written = source + tables
        val lines = GameplayLocalization.loadedSections("en").getValue("status").values
        // Sent by the signaling server, or put together from two parts.
        val elsewhere = listOf(
            "room full (max", "rate limit exceeded", "host transfer refused:", "peerId already active in room",
            "No Bluetooth table with code", "Could not erase your profile and records"
        )
        val stale = lines.filter { line ->
            elsewhere.none { line.startsWith(it) } && line.split("%s", "%d").any { it.isNotBlank() && !written.contains(it) }
        }
        assertEquals("Lines the code no longer writes", emptyList<String>(), stale)

        val shown = Regex(
            "(?:\\b(?:onError|onStatus|onRegistrationError|onHandshakeFailed|onCameraError|reportError|reportStorageFailure|reject|rejectImport|fail)\\(\\s*|" +
                "\\b(?:pendingInviteNotice|statusMessage|usbDirectStatus|joinNotice|turnReplyNotice|relayError|banner|notice|status|lastError|storageNotice) = )" +
                "\"([^\"$\\\\]*[a-z] [^\"$\\\\]*)\""
        ).findAll(source).map { it.groupValues[1] }.toSet()
        assertTrue("The scan should find the lines it checks", shown.size > 60)
        val refusals = Regex("PlayResult\\(false, \"([^\"$]+)\"").findAll(tables).map { it.groupValues[1] }.toSet()
        assertTrue("The scan should find the refused moves", refusals.size > 5)
        val untranslated = (shown + refusals).filter { GameplayLocalization.status(it, "de") == it }
        assertEquals("Lines missing from the catalog's status section", emptyList<String>(), untranslated)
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
