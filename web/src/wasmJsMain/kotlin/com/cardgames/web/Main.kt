package com.cardgames.web

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.window.ComposeViewport
import com.cardgames.app.ui.theme.WebFonts
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.model.AdventurousHouseRules
import com.cardgames.core.model.BotIdentityCatalog
import com.cardgames.core.platform.CoreResources
import com.cardgames.core.tutorial.LessonLocalization
import kotlinx.browser.document
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

/** Catalog text lives next to the page (copied from :core at build time) and is fetched on demand. */
object CatalogLoader {
    /** Files fetched successfully; a failed fetch stays out so choosing that language again retries it. */
    private val loadedPaths = mutableSetOf<String>()

    /** The letters and signs in each language's files. */
    private val letters = HashMap<String, MutableSet<Int>>()

    /** Loads the texts of [tag]. False when its game and screen texts didn't arrive, so English would show instead. */
    suspend fun ensureLocale(tag: String): Boolean {
        val code = CatalogLocalizationRegistry.normalizeLocale(tag)
        val paths = listOf("en", code).distinct().flatMap { lang ->
            // English glossary and house-rule text is built into the engine; only translations are files.
            listOf("catalog/i18n/$lang.json", "catalog/i18n/gameplay/$lang.json") +
                if (lang == "en") emptyList() else listOf("catalog/i18n/glossary/$lang.json", "catalog/i18n/houserules/$lang.json")
        }
        load(paths)
        return "catalog/i18n/$code.json" in loadedPaths && "catalog/i18n/gameplay/$code.json" in loadedPaths
    }

    /**
     * Loads the lessons in the language of [tag], which are too large to make the start wait for them. True when
     * they came in now, so what is on the screen has to be written again. English ones are built into the engine.
     */
    suspend fun ensureLessons(tag: String): Boolean {
        val path = LessonLocalization.resourcePath(CatalogLocalizationRegistry.normalizeLocale(tag)) ?: return false
        return path !in loadedPaths && path in load(listOf(path))
    }

    /** Fetches those of [paths] that aren't here yet, and answers which of them arrived. */
    private suspend fun load(paths: List<String>): Set<String> {
        val arrived = mutableSetOf<String>()
        MainScope().run {
            paths.filter { it !in loadedPaths }.map { path -> async { path to Browser.fetchText(path) } }.awaitAll()
        }.forEach { (path, text) ->
            if (text != null) {
                CoreResources.register(path, text)
                loadedPaths += path
                arrived += path
                addLetters(text, letters.getOrPut(path.substringAfterLast('/').removeSuffix(".json")) { HashSet() })
            }
        }
        return arrived
    }

    private fun addLetters(text: String, to: MutableSet<Int>) {
        // Nearly every character repeats, so a table keeps the set small and this quick for a megabyte of text.
        val seen = BooleanArray(Char.MAX_VALUE.code + 1)
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            if (c.isHighSurrogate() && i < text.length && text[i].isLowSurrogate()) {
                to += 0x10000 + ((c.code - 0xD800) shl 10) + (text[i++].code - 0xDC00)
            } else if (c > ' ' && !seen[c.code]) {
                seen[c.code] = true
                to += c.code
            }
        }
    }

    /** Every letter and sign the game shows in [code]: its texts and the English ones, the list of languages, AI Players' names and suits. */
    fun lettersOf(code: String): String {
        val all = HashSet<Int>()
        letters["en"]?.let { all += it }
        letters[code]?.let { all += it }
        addLetters(CatalogLocalizationRegistry.supportedLocales.joinToString("") { it.nativeLabel }, all)
        addLetters(BotIdentityCatalog.BOT_EMOJI, all)
        addLetters(AdventurousHouseRules.ALL_SUIT_OPTIONS.joinToString("") { it.glyph }, all)
        return buildString {
            for (point in all.sorted()) {
                if (point < 0x10000) append(point.toChar()) else {
                    append((0xD800 + ((point - 0x10000) shr 10)).toChar())
                    append((0xDC00 + ((point - 0x10000) and 0x3FF)).toChar())
                }
                append(' ')
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    MainScope().launch {
        val fonts = listOf("fonts/fraunces.ttf", "fonts/plus_jakarta_sans.ttf").map { url ->
            async { Browser.fetchBytes(url) }
        }
        val keptFonts = async { loadKeptFonts() }
        CatalogLoader.ensureLocale(CatalogLocalizationRegistry.resolveEffectiveLocale(WebPrefs.languageTag, Browser.language()).code)
        val (display, body) = fonts.awaitAll()
        if (display != null) {
            WebFonts.display = FontFamily(
                Font("fraunces", display, FontWeight.Normal),
                Font("fraunces-bold", display, FontWeight.Bold)
            )
        }
        if (body != null) {
            WebFonts.body = FontFamily(
                Font("jakarta", body, FontWeight.Normal),
                Font("jakarta-medium", body, FontWeight.Medium),
                Font("jakarta-bold", body, FontWeight.Bold)
            )
        }
        val standInClipboard = Browser.installClipboardStandIn()
        Browser.keepTypedOrder()
        val kept = keptFonts.await()
        document.getElementById("loading")?.remove()
        ComposeViewport(document.body!!) {
            WithKeptFonts(kept) {
                if (standInClipboard) PlainHttpClipboard { WebApp() } else WebApp()
            }
        }
    }
}
