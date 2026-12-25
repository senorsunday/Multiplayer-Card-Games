package com.cardgames.web

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.window.ComposeViewport
import com.cardgames.app.ui.theme.WebFonts
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.platform.CoreResources
import kotlinx.browser.document
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

/** Catalog text lives next to the page (copied from :core at build time) and is fetched on demand. */
object CatalogLoader {
    /** Files fetched successfully; a failed fetch stays out so choosing that language again retries it. */
    private val loadedPaths = mutableSetOf<String>()

    suspend fun ensureLocale(tag: String) {
        val code = CatalogLocalizationRegistry.normalizeLocale(tag)
        val paths = listOf("en", code).distinct().flatMap { lang ->
            // English glossary and house-rule text is built into the engine; only translations are files.
            listOf("catalog/i18n/$lang.json", "catalog/i18n/gameplay/$lang.json") +
                if (lang == "en") emptyList() else listOf("catalog/i18n/glossary/$lang.json", "catalog/i18n/houserules/$lang.json")
        }.filter { it !in loadedPaths }
        if (paths.isEmpty()) return
        MainScope().run {
            paths.map { path -> async { path to Browser.fetchText(path) } }.awaitAll()
        }.forEach { (path, text) ->
            if (text != null) {
                CoreResources.register(path, text)
                loadedPaths += path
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
        CatalogLoader.ensureLocale(Browser.language())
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
        document.getElementById("loading")?.remove()
        ComposeViewport(document.body!!) {
            if (standInClipboard) PlainHttpClipboard { WebApp() } else WebApp()
        }
    }
}
