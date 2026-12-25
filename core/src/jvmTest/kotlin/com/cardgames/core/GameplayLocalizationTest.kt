package com.cardgames.core

import com.cardgames.core.catalog.CatalogLocalizationBundle
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.EstimatedDuration
import com.cardgames.core.catalog.GameNightVibe
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.LocalizedPresetText
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.FairPlayMode
import com.cardgames.core.model.PlayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class GameplayLocalizationTest {
    private val locales = CatalogLocalizationRegistry.supportedLocales.map { it.code }

    @Test
    fun deviceLanguageTagsResolveToASupportedLanguage() {
        val expected = mapOf(
            "es-MX" to "es", "PT_br" to "pt", " fr " to "fr", "zh-Hans-CN" to "zh", "zh-HK" to "yue", "zh_MO" to "yue",
            "yue-Hant-HK" to "yue", "fil-PH" to "tl", "tl" to "tl", "xx" to "en", "-" to "en"
        )
        for ((tag, code) in expected) {
            assertEquals(tag, code, CatalogLocalizationRegistry.resolveEffectiveLocale(tag).code)
            // "System" and a blank preference both follow the device.
            assertEquals(tag, code, CatalogLocalizationRegistry.resolveEffectiveLocale("system", tag).code)
            assertEquals(tag, code, CatalogLocalizationRegistry.resolveEffectiveLocale("", tag).code)
        }
        assertEquals("de", CatalogLocalizationRegistry.resolveEffectiveLocale("de", "ja-JP").code)
    }

    @Test
    fun everyNamedChoiceHasTextInEveryLanguage() {
        val missing = "?"
        for (locale in locales) {
            val texts = buildMap {
                for (family in DefaultFamilyRegistry.create().allPresets().map { it.familyId }.distinct()) {
                    put(family, GameplayLocalization.familyName(family, locale, missing))
                }
                for (mode in PlayMode.entries) put("play ${mode.name}", GameplayLocalization.playModeLabel(mode.name, locale, missing))
                for (mode in FairPlayMode.entries) {
                    put("title ${mode.name}", GameplayLocalization.fairPlayTitle(mode.name, locale, missing))
                    put("badge ${mode.name}", GameplayLocalization.fairPlayBadge(mode.name, locale, missing))
                    put("why ${mode.name}", GameplayLocalization.fairPlayExplanation(mode.name, locale, missing))
                }
                for (vibe in GameNightVibe.entries) {
                    put("vibe ${vibe.name}", GameplayLocalization.vibeTitle(vibe.name, locale, missing))
                    put("about ${vibe.name}", GameplayLocalization.vibeSubtitle(vibe.name, locale, missing))
                }
                for (duration in EstimatedDuration.entries) put(duration.name, GameplayLocalization.shortDuration(duration, locale))
            }
            assertEquals(locale, emptyList<String>(), texts.filterValues { it == missing || it.isBlank() || '%' in it }.keys.toList())
        }
    }

    @Test
    fun discoveryStatusIsTranslatedAndUnknownStatusShownAsIs() {
        fun status(raw: String?, scanning: Boolean = false, locale: String = "es") =
            GameplayLocalization.discoveryStatus(raw, scanning, "Buscando", locale)
        assertEquals("Buscando", status(null, scanning = true))
        assertEquals(status("Ready"), status(" "))
        for (raw in listOf("Scanning Wi-Fi...", "Scanning Nearby...", "Connected • No public rooms", "3 open")) {
            assertTrue("$raw stays English in Spanish", status(raw) != raw)
        }
        assertTrue(status("3 open"), "3" in status("3 open"))
        assertEquals("many open", status("many open"))
        assertEquals("Radio is off", status("Radio is off"))
    }

    @Test
    fun suitListsAreNamedAndNumbersKeepTheirDirectionInRightToLeftText() {
        assertEquals(
            listOf("SPADES", "HEARTS").joinToString(", ") { GameplayLocalization.suitName(it, "de") },
            GameplayLocalization.formatCustomSuitsValue(" spades ,, HEARTS", "de")
        )
        assertEquals(" , ", GameplayLocalization.formatCustomSuitsValue(" , ", "de"))
        assertEquals("Moonbeams", GameplayLocalization.suitName("MOONBEAMS", "de"))
        assertEquals("-26", GameplayLocalization.bidiIsolateLtr("-26", "en"))
        assertEquals("\u2066-26\u2069", GameplayLocalization.bidiIsolateLtr("-26", "ar"))
    }

    @Test
    fun aPatternThatCannotBeFormattedIsShownRatherThanCrashing() {
        assertEquals("%d cards", GameplayLocalization.formatPattern("%d cards", "en", "three"))
        assertEquals("no_such_key", GameplayLocalization.format("logs", "no_such_key", "ja", 1))
    }

    @Test
    fun manyThreadsReadingTextAtOnceAllGetTheRightLanguage() {
        val threads = 8
        val expected = locales.associateWith { GameplayLocalization.loadedSections(it).getValue("families") }
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val start = CyclicBarrier(threads)
            val results = (0 until threads).map { n ->
                pool.submit(Callable {
                    start.await(10, TimeUnit.SECONDS)
                    (0 until 2_000).count { i ->
                        val locale = locales[(i + n) % locales.size]
                        expected.getValue(locale).any { (id, name) -> GameplayLocalization.familyName(id, locale) != name }
                    }
                })
            }
            assertEquals(List(threads) { 0 }, results.map { it.get(30, TimeUnit.SECONDS) })
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun anExportedCatalogReadsBackExactly() {
        val awkward = "Quote \" slash \\ line\nbreak\ttab\rreturn \u0007 bell, é 日本 ♠"
        val text = LocalizedPresetText(
            displayName = awkward, summary = "s", objective = "", turnFlow = "t", scoringSummary = "p", history = "h",
            funFact = "f", tutorialStepTitles = listOf("One", awkward), setupDetail = "d"
        )
        val bundle = CatalogLocalizationBundle(
            locale = "en", presetCount = 2,
            facets = mapOf("region" to mapOf(awkward to "x", "b" to "y"), "minAge" to emptyMap()),
            presets = mapOf("one" to text, "two" to text.copy(displayName = "Two", tutorialStepTitles = emptyList()))
        )
        val json = CatalogLocalizationRegistry.exportBundleToJson(bundle)
        assertEquals(bundle, CatalogLocalizationRegistry.parseBundleJson(json, "en"))
    }

    /** Every line must be recognised as its own message, not as a looser one that also fits. */
    @Test
    fun everyStatusLineIsRecognisedInEveryLanguage() {
        val english = GameplayLocalization.loadedSections("en").getValue("status")
        val placeholder = Regex("%[sd]")
        for ((key, text) in english) {
            val args: List<Any> = placeholder.findAll(text).mapIndexed { i, m -> if (m.value == "%d") (7 + i) as Any else "Zed$i" }.toList()
            var next = 0
            val line = placeholder.replace(text) { args[next++].toString() }
            for (lang in locales) {
                val expected = if (lang == "en") line else GameplayLocalization.format("status", key, lang, *args.toTypedArray())
                assertEquals("$lang $key", expected, GameplayLocalization.status(line, lang))
            }
        }
    }

    @Test
    fun valuesInsideAStatusLineAreTranslatedToo() {
        fun es(line: String) = GameplayLocalization.status(line, "es")
        fun text(key: String, vararg args: Any?) = GameplayLocalization.format("status", key, "es", *args)
        fun keyOf(line: String) = GameplayLocalization.loadedSections("en").getValue("status").entries.first { it.value == line }.key

        val reason = text(keyOf("USB access was denied, so the other phone can't connect. Allow USB access and try again."))
        assertEquals(
            text(keyOf("Couldn't start: %s"), reason),
            es("Couldn't start: USB access was denied, so the other phone can't connect. Allow USB access and try again.")
        )
        val sameWifi = GameplayLocalization.app("connection_SAME_WIFI", "es")
        assertTrue(es("Ana now plays over Same Wi-Fi (LAN). Their Seat waits for them to join, or you can let an AI hold it.").contains(sameWifi))
        // What failed is translated even when the reason is the system's own words.
        assertEquals(text(keyOf("Could not save your name")) + ": ENOSPC", es("Could not save your name: ENOSPC"))
        for (line in listOf("", "ENOSPC: disk full", "Sala lista", "Ana: hola")) assertEquals(line, es(line))
    }
}
