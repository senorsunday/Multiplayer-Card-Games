package com.cardgames.app

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.cardgames.app.data.AppThemeMode
import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.PUBLISHED_WEB_BUILD_URL
import com.cardgames.app.network.RelayTvLink
import com.cardgames.app.ui.AppStringsCatalog
import com.cardgames.app.ui.LocalAppLocale
import com.cardgames.app.ui.LocalAppStrings
import com.cardgames.app.ui.TvScreen
import com.cardgames.app.ui.TvScreenState
import com.cardgames.app.ui.theme.CardGamesTheme
import com.cardgames.core.catalog.CatalogLocalizationRegistry

/**
 * The app on Android TV: party mode's TV side and nothing else (docs/adr/0004). It shows the table and
 * never takes a Seat. Phones join from their browser, so nobody needs to install anything.
 */
class TvActivity : ComponentActivity() {
    private val main = Handler(Looper.getMainLooper())
    private val state = mutableStateOf<TvScreenState?>(null)
    private lateinit var tv: RelayTvLink
    /** Set while showing one open table without a party. */
    private var watching by mutableStateOf(false)
    /** What to do once the party that phones have joined may end; set while the TV asks. */
    private var afterParty by mutableStateOf<(() -> Unit)?>(null)

    private val tick = object : Runnable {
        override fun run() {
            tv.party.tick(SystemClock.elapsedRealtime())
            main.postDelayed(this, 1_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Nobody touches the remote during a game.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val store = LocalPersistenceRepository(applicationContext)
        val prefs = store.loadUiPreferences()
        val settings = store.loadNetworkSettings()
        /** Runs [then], which ends the party, once whoever holds the remote agrees if phones are in it. */
        fun endParty(then: () -> Unit) {
            if (state.value?.players.isNullOrEmpty()) then() else afterParty = then
        }
        fun open(tableCode: String?) {
            if (::tv.isInitialized) tv.close()
            lateinit var made: RelayTvLink
            made = RelayTvLink(
                settings = settings,
                post = { main.post(it) },
                nowMs = SystemClock::elapsedRealtime,
                onChange = { if (tv === made) state.value = TvScreenState.of(made.party) }
            )
            tv = made
            state.value = TvScreenState.of(made.party)
            watching = tableCode != null
            if (tableCode != null) made.party.showTable(tableCode) else made.party.start()
        }
        open(null)
        main.postDelayed(tick, 1_000)

        setContent {
            val locale = CatalogLocalizationRegistry.resolveEffectiveLocale(
                preferredTag = prefs.languageTag,
                systemLocaleTag = resources.configuration.locales[0].toLanguageTag()
            )
            CompositionLocalProvider(
                LocalAppLocale provides locale,
                LocalAppStrings provides AppStringsCatalog.forLocale(locale.code),
                LocalLayoutDirection provides if (locale.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            ) {
                CardGamesTheme(
                    themeMode = AppThemeMode.DARK,
                    highContrast = prefs.highContrast,
                    reduceMotion = prefs.reduceMotion,
                    feltTheme = prefs.feltTheme,
                    cardBackPattern = prefs.cardBackPattern
                ) {
                    val inParty = !state.value?.players.isNullOrEmpty()
                    BackHandler(enabled = watching || inParty) { if (watching) open(null) else endParty { finish() } }
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        // Some TVs cut off the edges of the picture.
                        Box(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 18.dp)) {
                            state.value?.let { shown ->
                                TvScreen(
                                    state = shown,
                                    joinUrl = { "$PUBLISHED_WEB_BUILD_URL#party=$it" },
                                    siteLabel = PUBLISHED_WEB_BUILD_URL.substringAfter("://").trimEnd('/'),
                                    skin = prefs.preferredSkin,
                                    onShowTable = { code -> endParty { open(code) } },
                                    onFullScreen = null,
                                    onExit = { if (watching) open(null) else endParty { finish() } },
                                    askingToEnd = afterParty != null,
                                    onEndParty = {
                                        val then = afterParty
                                        afterParty = null
                                        then?.invoke()
                                    },
                                    onKeepParty = { afterParty = null }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        if (::tv.isInitialized) tv.close()
        super.onDestroy()
    }
}
