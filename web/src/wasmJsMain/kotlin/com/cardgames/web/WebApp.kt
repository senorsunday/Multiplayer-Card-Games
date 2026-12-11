package com.cardgames.web

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.cardgames.app.BrowseFilterState
import com.cardgames.app.ui.AppStringsCatalog
import com.cardgames.app.ui.BrowseCatalogScreen
import com.cardgames.app.ui.GlossaryDetailScreen
import com.cardgames.app.ui.GlossaryIndexScreen
import com.cardgames.app.ui.LanguagePickerDialog
import com.cardgames.app.ui.LocalAppLocale
import com.cardgames.app.ui.LocalAppStrings
import com.cardgames.app.ui.PlayHomeScreen
import com.cardgames.app.ui.TutorialWalkthroughScreen
import com.cardgames.app.ui.theme.CardGamesTheme
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.LearnerOverlayConfig
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.model.Ruleset
import com.cardgames.core.protocol.MessageTurnCodec

sealed class WebScreen {
    data object Home : WebScreen()
    data object Browse : WebScreen()
    data object Glossary : WebScreen()
    data class GlossaryEntry(val id: String) : WebScreen()
    data class Tutorial(val preset: PresetMetadata, val ruleset: Ruleset) : WebScreen()
    data class Lobby(val preset: PresetMetadata, val ruleset: Ruleset, val overlay: LearnerOverlayConfig = LearnerOverlayConfig()) : WebScreen()
    data class Join(val roomCode: String? = null, val rtcOffer: String? = null) : WebScreen()
    data class Table(val session: TableSession) : WebScreen()
    data object About : WebScreen()
}

/** App-wide state for this tab. Nothing here outlives the tab except what [WebPrefs] stores. */
class WebAppState {
    val registry = DefaultFamilyRegistry.create()
    var profile by mutableStateOf(WebPrefs.loadOrCreateProfile())
    var screen by mutableStateOf<WebScreen>(WebScreen.Home)
    var languageTag by mutableStateOf(CatalogLocalizationRegistry.SYSTEM_LOCALE_TAG)
    var favorites by mutableStateOf(WebPrefs.favorites())
    var recents by mutableStateOf(WebPrefs.recents())
    var filter by mutableStateOf(BrowseFilterState())
    var skin by mutableStateOf(RegionalSuitSkin.FRENCH_CLASSIC)
    var notice by mutableStateOf<String?>(null)

    fun open(screen: WebScreen) {
        (this.screen as? WebScreen.Table)?.session?.takeIf { screen !is WebScreen.Table }?.close()
        this.screen = screen
    }

    fun toggleFavorite(id: String) {
        favorites = if (id in favorites) favorites - id else favorites + id
        WebPrefs.saveFavorites(favorites)
    }

    fun openLobby(preset: PresetMetadata, ruleset: Ruleset) {
        WebPrefs.pushRecent(preset.id)
        recents = WebPrefs.recents()
        open(WebScreen.Lobby(preset, ruleset))
    }

    /** Deep links: `#join=ROOM`, `#rtc=OFFER`, `#turn=MCGT2:…`. */
    fun handleHash() {
        val hash = Browser.hash().removePrefix("#")
        if (hash.isBlank()) return
        val key = hash.substringBefore('=')
        val value = hash.substringAfter('=', "")
        when (key) {
            "join" -> open(WebScreen.Join(roomCode = value.uppercase()))
            "rtc" -> open(WebScreen.Join(rtcOffer = value))
            "turn" -> openTurnCode(value)
        }
        Browser.clearHash()
    }

    fun openTurnCode(raw: String) {
        val code = MessageTurnCodec.extractCode(raw)
        val packet = code?.let { runCatching { MessageTurnCodec.decode(it) }.getOrNull() }
        if (packet == null || !packet.verifySignature()) {
            notice = "That turn link is damaged or its signature doesn't check out."
            return
        }
        val preset = registry.getPreset(packet.resyncState.presetId)
        if (preset == null) {
            notice = "That turn is for a game this version doesn't know."
            return
        }
        val session = runCatching { TurnGuestSession(profile, packet, preset) }.getOrNull()
        if (session == null) {
            notice = "Couldn't rebuild that table from the turn code."
            return
        }
        open(WebScreen.Table(session))
    }
}

@androidx.compose.runtime.Composable
fun WebApp() {
    val app = remember { WebAppState() }
    val locale = remember(app.languageTag) {
        CatalogLocalizationRegistry.resolveEffectiveLocale(app.languageTag, Browser.language())
    }
    var catalogReady by remember { mutableStateOf(0) }
    LaunchedEffect(locale.code) {
        CatalogLoader.ensureLocale(locale.code)
        catalogReady++
    }
    LaunchedEffect(Unit) {
        app.handleHash()
        onHashChange { app.handleHash() }
    }
    val strings = remember(locale.code, catalogReady) { AppStringsCatalog.forLocale(locale.code) }
    var showLanguagePicker by remember { mutableStateOf(false) }

    CompositionLocalProvider(
        LocalAppLocale provides locale,
        LocalAppStrings provides strings,
        LocalLayoutDirection provides if (locale.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        CardGamesTheme {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxSize()) {
                    when (val screen = app.screen) {
                        WebScreen.Home -> WebShell(app, onLanguage = { showLanguagePicker = true }) {
                            PlayHomeScreen(
                                registry = app.registry,
                                profile = app.profile,
                                favoritePresetIds = app.favorites,
                                pausedMatches = emptyList(),
                                recentPresetIds = app.recents,
                                customGameNames = emptyMap(),
                                currentLobbySeatCount = null,
                                hasActiveNotification = false,
                                preferredSkin = app.skin,
                                isExpandedWidth = Browser.isWideScreen(),
                                onResumePausedMatch = {},
                                onDeletePausedMatch = {},
                                onOpenHostPicker = { app.open(WebScreen.Browse) },
                                onOpenJoinLobby = { app.open(WebScreen.Join()) },
                                onOpenAiPicker = { app.open(WebScreen.Browse) },
                                onOpenGameNightPicker = { app.open(WebScreen.Browse) },
                                onSurpriseMe = {
                                    val p = app.registry.allPresets().random()
                                    app.openLobby(p, p.defaultRuleset)
                                },
                                onOpenBrowseFamily = { family ->
                                    app.filter = BrowseFilterState(selectedFamilyId = family)
                                    app.open(WebScreen.Browse)
                                },
                                onOpenBrowseForLobby = { app.open(WebScreen.Browse) },
                                onOpenProfileTab = { app.open(WebScreen.About) },
                                onOpenLanguagePicker = { showLanguagePicker = true },
                                onSelectPreset = { p, r -> app.openLobby(p, r) },
                                onOpenTutorial = { p, r -> app.open(WebScreen.Tutorial(p, r)) },
                                onOpenGlossary = { app.open(WebScreen.Glossary) },
                                onToggleFavorite = { app.toggleFavorite(it) }
                            )
                        }
                        WebScreen.Browse -> WebShell(app, onLanguage = { showLanguagePicker = true }) {
                            BrowseCatalogScreen(
                                registry = app.registry,
                                filterState = app.filter,
                                favoritePresetIds = app.favorites,
                                savedRulesets = emptyList(),
                                recentPresetIds = app.recents,
                                customGameNames = emptyMap(),
                                currentLobbySeatCount = null,
                                preferredSkin = app.skin,
                                showPermanentFilterPane = Browser.isWideScreen(),
                                onUpdateFilter = { f -> app.filter = f(app.filter) },
                                onClearFilters = { app.filter = BrowseFilterState() },
                                onToggleFavorite = { app.toggleFavorite(it) },
                                onSelectPreset = { p, r -> app.openLobby(p, r) }
                            )
                        }
                        WebScreen.Glossary -> GlossaryIndexScreen(
                            registry = app.registry,
                            onOpenEntry = { app.open(WebScreen.GlossaryEntry(it)) },
                            onBack = { app.open(WebScreen.Home) }
                        )
                        is WebScreen.GlossaryEntry -> GlossaryDetailScreen(
                            entryId = screen.id,
                            registry = app.registry,
                            preferredSkin = app.skin,
                            onSelectPreset = { p, r -> app.openLobby(p, r) },
                            onOpenRelatedTerm = { app.open(WebScreen.GlossaryEntry(it)) },
                            onBack = { app.open(WebScreen.Glossary) }
                        )
                        is WebScreen.Tutorial -> TutorialWalkthroughScreen(
                            preset = screen.preset,
                            ruleset = screen.ruleset,
                            onBack = { app.open(WebScreen.Home) },
                            onStartGuidedPractice = { p, r, overlay -> app.open(WebScreen.Lobby(p, r, overlay)) },
                            onOpenLobby = { p, r -> app.openLobby(p, r) }
                        )
                        is WebScreen.Lobby -> LobbyScreen(app, screen, locale.code)
                        is WebScreen.Join -> JoinScreen(app, screen)
                        is WebScreen.Table -> TableScreen(app, screen.session, locale.code)
                        WebScreen.About -> AboutScreen(app)
                    }
                    app.notice?.let { msg ->
                        AlertDialog(
                            onDismissRequest = { app.notice = null },
                            confirmButton = { TextButton(onClick = { app.notice = null }) { Text("OK") } },
                            text = { Text(msg) }
                        )
                    }
                    if (showLanguagePicker) {
                        LanguagePickerDialog(
                            selectedPreferenceTag = app.languageTag,
                            detectedSystemLocale = CatalogLocalizationRegistry.resolveEffectiveLocale(
                                CatalogLocalizationRegistry.SYSTEM_LOCALE_TAG, Browser.language()
                            ),
                            onSelectLanguageTag = { app.languageTag = it; showLanguagePicker = false },
                            onDismiss = { showLanguagePicker = false }
                        )
                    }
                }
            }
        }
    }
}

@JsFun("(cb) => window.addEventListener('hashchange', () => cb())")
private external fun onHashChange(cb: () -> Unit)
