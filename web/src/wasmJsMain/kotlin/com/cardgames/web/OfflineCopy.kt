package com.cardgames.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.AppIcons
import com.cardgames.app.ui.LocalAppLocale
import com.cardgames.app.ui.SelectableText
import com.cardgames.app.ui.SettingsGroup
import com.cardgames.app.ui.theme.BodyFontFamily
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.multiplayer.ConnectionKind
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** The game's copy on this device, which `mcg-offline.js` and `sw.js` keep for a game on the home screen (docs/adr/0005). */
object OfflineCopy {
    /** Where the game is open, as far as keeping a copy goes. */
    enum class Place { NONE, APP, PROMPT, IOS, BROWSER }

    enum class Copy { NONE, SAVING, READY, FAILED }

    data class State(val place: Place, val copy: Copy, val newerReady: Boolean, val online: Boolean)

    var state by mutableStateOf(read())
        private set

    /** This visit saved the first copy, which the player is told once. */
    var justSaved by mutableStateOf(false)

    /** The newer version waits for the next start, as the player put its notice away. */
    var updateLater by mutableStateOf(false)

    val isOnline: Boolean get() = state.online

    /** Follows the copy from here on; call once. */
    fun follow() {
        jsFollow { look() }
        look()
    }

    private fun look() {
        val before = state
        state = read()
        if (before.copy == Copy.SAVING && state.copy == Copy.READY) justSaved = true
    }

    private fun read(): State {
        val (place, copy, newer, online) = jsOfflineState().split(',')
        return State(
            place = Place.entries.firstOrNull { it.name.equals(place, ignoreCase = true) } ?: Place.NONE,
            copy = Copy.entries.firstOrNull { it.name.equals(copy, ignoreCase = true) } ?: Copy.NONE,
            newerReady = newer == "true",
            online = online == "true"
        )
    }

    fun install() = jsInstall()

    fun retry() = jsRetryCopy()

    fun update() = jsUpdate()
}

/** True for a connection that can't work without internet. */
val ConnectionKind.needsInternet: Boolean
    get() = this == ConnectionKind.RELAY_ROOM_CODE || this == ConnectionKind.BROWSER_DIRECT_INVITE

/**
 * Compose downloads fonts for the letters that the game's own fonts lack when they first show, which is too
 * late offline. So while there is a copy, every letter of the chosen language is laid out once, out of sight:
 * that fetches their fonts, and `sw.js` keeps them for [WithKeptFonts].
 */
@Composable
fun KeepFontsFor(localeCode: String, catalogRevision: Int) {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val ready = OfflineCopy.state.copy == OfflineCopy.Copy.READY
    LaunchedEffect(ready, localeCode, catalogRevision) {
        if (!ready) return@LaunchedEffect
        val letters = CatalogLoader.lettersOf(localeCode)
        // Compose drops what is asked while it downloads fonts for something else, so ask again later.
        // Letters that have their font by then ask for nothing.
        for (pause in listOf(0, 5, 20, 60)) {
            delay(pause.seconds)
            measurer.measure(letters, TextStyle(fontFamily = BodyFontFamily))
        }
    }
}

/** The fonts kept with the copy, by address. */
suspend fun loadKeptFonts(): Map<String, ByteArray> = coroutineScope {
    val addresses = suspendCoroutine { cont -> jsKeptFonts { cont.resume(it) } }.split('\n').filter { it.isNotEmpty() }
    addresses.map { address -> async { address to Browser.fetchBytes(address) } }.awaitAll()
        .mapNotNull { (address, bytes) -> bytes?.let { address to it } }.toMap()
}

/**
 * Shows [content] once Compose knows the [kept] fonts, as if it had downloaded them itself. Left to choose
 * again offline, it could ask for others: which fonts it picks depends on the letters that show first.
 */
@Composable
fun WithKeptFonts(kept: Map<String, ByteArray>, content: @Composable () -> Unit) {
    val resolver = LocalFontFamilyResolver.current
    var known by remember { mutableStateOf(kept.isEmpty()) }
    LaunchedEffect(Unit) {
        for ((address, bytes) in kept) {
            runCatching { resolver.preload(FontFamily(Font(address, bytes))) }.onFailure { Browser.log("A kept font can't be read: $address") }
        }
        known = true
    }
    if (known) content()
}

/** On every tab of the installed game: how saving it goes, and a newer version that is ready. */
@Composable
fun OfflineBar(app: WebAppState) {
    val state = OfflineCopy.state
    if (state.place != OfflineCopy.Place.APP) return
    val uiLoc = LocalAppLocale.current.code
    val dismiss = GameplayLocalization.web("dismiss", uiLoc)
    when {
        state.copy == OfflineCopy.Copy.SAVING -> Bar(GameplayLocalization.web("offlineSaving", uiLoc))
        state.copy == OfflineCopy.Copy.FAILED -> Bar(GameplayLocalization.web("offlineFailed", uiLoc)) {
            TextButton(onClick = { OfflineCopy.retry() }) { Text(GameplayLocalization.app("tryAgain", uiLoc)) }
        }
        OfflineCopy.justSaved -> Bar(GameplayLocalization.web("offlineReady", uiLoc)) {
            TextButton(onClick = { OfflineCopy.justSaved = false }) { Text(dismiss) }
        }
        // Updating loads the page again, which would take this phone out of a party.
        state.newerReady && !OfflineCopy.updateLater && app.party == null -> Bar(GameplayLocalization.web("newVersionReady", uiLoc)) {
            TextButton(onClick = { OfflineCopy.update() }) { Text(GameplayLocalization.web("update", uiLoc)) }
            TextButton(onClick = { OfflineCopy.updateLater = true }) { Text(dismiss) }
        }
    }
}

@Composable
private fun Bar(text: String, actions: @Composable () -> Unit = {}) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }
            )
            actions()
        }
    }
}

/** In Settings: how to put the game on a home screen, and whether it opens without internet yet. */
@Composable
fun OfflineSettings() {
    val state = OfflineCopy.state
    if (state.place == OfflineCopy.Place.NONE) return
    val uiLoc = LocalAppLocale.current.code
    SettingsGroup(GameplayLocalization.web("playWithoutInternet", uiLoc), icon = AppIcons.Wifi) {
        SelectableText {
            Text(
                when (state.place) {
                    OfflineCopy.Place.APP -> when (state.copy) {
                        OfflineCopy.Copy.READY -> GameplayLocalization.web("offlineKept", uiLoc)
                        OfflineCopy.Copy.FAILED -> GameplayLocalization.web("offlineFailed", uiLoc)
                        else -> GameplayLocalization.web("offlineSaving", uiLoc)
                    }
                    OfflineCopy.Place.IOS -> GameplayLocalization.web("offlineOnIphone", uiLoc)
                    OfflineCopy.Place.PROMPT -> GameplayLocalization.web("offlineInstall", uiLoc)
                    else -> GameplayLocalization.web("offlineInBrowser", uiLoc)
                },
                style = MaterialTheme.typography.bodyMedium
            )
        }
        when {
            state.place == OfflineCopy.Place.PROMPT ->
                Button(onClick = { OfflineCopy.install() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(GameplayLocalization.web("install", uiLoc)) }
            state.place == OfflineCopy.Place.APP && state.copy == OfflineCopy.Copy.FAILED ->
                OutlinedButton(onClick = { OfflineCopy.retry() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(GameplayLocalization.app("tryAgain", uiLoc)) }
            state.newerReady ->
                Button(onClick = { OfflineCopy.update() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(GameplayLocalization.web("update", uiLoc)) }
        }
    }
}

@JsFun("() => window.mcgOffline ? window.mcgOffline.state() : 'none,none,false,' + (navigator.onLine !== false)")
private external fun jsOfflineState(): String

@JsFun("(cb) => { if (window.mcgOffline) window.mcgOffline.listen(() => cb()); }")
private external fun jsFollow(cb: () -> Unit)

@JsFun("(cb) => { if (window.mcgOffline) window.mcgOffline.fonts().then((list) => cb(list.join('\\n'))); else cb(''); }")
private external fun jsKeptFonts(cb: (String) -> Unit)

@JsFun("() => { window.mcgOffline.install(); }")
private external fun jsInstall()

@JsFun("() => { window.mcgOffline.retry(); }")
private external fun jsRetryCopy()

@JsFun("() => { window.mcgOffline.update(); }")
private external fun jsUpdate()
