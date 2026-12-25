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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.cardgames.app.BrowseFilterState
import com.cardgames.app.ui.AppStringsCatalog
import com.cardgames.app.ui.BrowseCatalogScreen
import com.cardgames.app.ui.GameBuilderScreen
import com.cardgames.app.ui.GameEditorScreen
import com.cardgames.app.ui.GlossaryDetailScreen
import com.cardgames.app.ui.GlossaryIndexScreen
import com.cardgames.app.ui.LanguagePickerDialog
import com.cardgames.app.ui.LocalAppLocale
import com.cardgames.app.ui.LocalAppStrings
import com.cardgames.app.ui.LocalWindowLayout
import com.cardgames.app.ui.ProvideWindowLayout
import com.cardgames.app.ui.SelectableText
import com.cardgames.app.ui.WidthClass
import com.cardgames.app.ui.PlayHomeScreen
import com.cardgames.app.ui.TutorialWalkthroughScreen
import com.cardgames.app.ui.theme.CardGamesTheme
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.GlossaryCategory
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.LearnerOverlayConfig
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.model.Ruleset
import com.cardgames.core.navigation.HistoryEntries
import com.cardgames.core.protocol.MessageTurnCodec

sealed class WebScreen {
    data object Home : WebScreen()
    data object Browse : WebScreen()
    data object Glossary : WebScreen()
    data class GlossaryEntry(val id: String) : WebScreen()
    data class Tutorial(val preset: PresetMetadata, val ruleset: Ruleset) : WebScreen()
    data class Lobby(val preset: PresetMetadata, val ruleset: Ruleset, val overlay: LearnerOverlayConfig = LearnerOverlayConfig(), val seatCount: Int? = null) : WebScreen()
    /** The Player's own games and the kinds to build new ones from. */
    data object Builder : WebScreen()
    data class GameEditor(val game: Ruleset) : WebScreen()
    data class Join(val roomCode: String? = null, val rtcOffer: String? = null) : WebScreen()
    data class Table(val session: TableSession) : WebScreen()
    /** This phone's place in a TV party; [code] is one it was invited to and hasn't joined yet. */
    data class Party(val code: String? = null) : WebScreen()
    /** This screen is the TV; [tableCode] is an open table to show straight away. */
    data class Tv(val tableCode: String? = null) : WebScreen()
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
    /** The Player's own games from the Game Builder. */
    var builtGames by mutableStateOf(WebPrefs.builtGames())
        private set
    var filter by mutableStateOf(BrowseFilterState())
    /** Glossary search and category, kept here so Back from an entry finds the same list. */
    var glossaryQuery by mutableStateOf("")
    var glossaryCategory by mutableStateOf<GlossaryCategory?>(null)
    var display by mutableStateOf(WebPrefs.display)
    var skin: RegionalSuitSkin
        get() = display.skin
        set(value) = updateDisplay(display.copy(skin = value))
    var notice by mutableStateOf<String?>(
        if (WebPrefs.profileStored) null
        else "This browser isn't saving your player identity (private browsing or storage turned off). " +
            "You can play, but after a reload you can't rejoin a Seat you joined online."
    )
    /** Set while the app asks whether to leave a table, so a game isn't lost to one stray press. */
    var confirmLeaveTable by mutableStateOf(false)
        private set
    /** What to do once the player agrees to leave the table; null goes back one screen. */
    private var afterLeaving: (() -> Unit)? = null
    /** The room of the online table this player last left, offered on the tabs so they can go back to it. */
    var leftRoom by mutableStateOf<String?>(null)

    /** Screens to return to with the browser's Back button or Escape; the tabs start a fresh stack. */
    private val backStack = mutableListOf<WebScreen>()
    /** Screens the browser's Forward button returns to, after Back. */
    private val forwardStack = mutableListOf<WebScreen>()

    /** The browser's history entries this app made, to tell how many screens Back or Forward moved. */
    private val entries = HistoryEntries(((Browser.nowMs() / 1000) % 2_000_000).toInt() * 1000)

    private fun pushEntry() = Browser.pushHistoryEntry(entries.push())

    private fun replaceEntry() = Browser.replaceHistoryEntry(entries.current)

    /**
     * Takes the place of the current entry, as replacing would, but also drops the browser's Forward
     * entries when there are any, to match the cleared forward stack. Replacing can't drop them, so
     * then it pushes a new entry instead, which becomes the base the in-app Back stops at.
     */
    private fun replaceEntryDroppingForward() {
        if (entries.hasForward) {
            pushEntry()
            entries.startHere()
        } else {
            replaceEntry()
        }
    }

    /** Numbers the page's first history entry; call once at start. */
    fun startHistory() = replaceEntry()
    val canGoBack: Boolean get() = screen != WebScreen.Home

    fun updateDisplay(next: WebDisplayPrefs) {
        display = next
        WebPrefs.display = next
    }

    /**
     * A guest's join attempt (relay or browser invite) until it becomes a table. Starting another
     * attempt, or another table, closes it, so a late answer can't open an old table over a new one.
     */
    var pendingGuestLink: com.cardgames.web.net.PeerLink? = null

    fun replacePendingGuestLink(link: com.cardgames.web.net.PeerLink?) {
        pendingGuestLink?.takeIf { it !== link }?.close()
        pendingGuestLink = link
    }

    /** The TV party this phone is in, whatever screen it shows. */
    var party by mutableStateOf<PartyMember?>(null)
        private set

    fun joinParty(code: String) {
        party?.leave()
        party = PartyMember(this, code)
        open(WebScreen.Party())
    }

    fun leaveParty() {
        party?.leave()
        party = null
        Browser.clearHash()
        open(WebScreen.Home)
    }

    val tableOnScreen: TableSession? get() = (screen as? WebScreen.Table)?.session

    fun isShowing(session: TableSession): Boolean = tableOnScreen === session

    fun open(screen: WebScreen) {
        if (screen == this.screen) return
        val leaving = (this.screen as? WebScreen.Table)?.session
        val arriving = (screen as? WebScreen.Table)?.session
        // Any table session that stops being shown is closed: its links don't outlive the screen.
        val closedLeaving = leaving != null && leaving !== arriving
        if (closedLeaving) closeTable(leaving!!)
        if (arriving != null) leftRoom = null
        // Leaving Join, or opening a different invite, abandons the join attempt; a guest table that
        // opened from it already took the link.
        if (screen !is WebScreen.Join || this.screen is WebScreen.Join) replacePendingGuestLink(null)
        forwardStack.clear()
        if (screen.isTab) {
            backStack.clear()
            if (screen != WebScreen.Home) backStack += WebScreen.Home
            replaceEntryDroppingForward()
        } else if (closedLeaving) {
            // Back can't return to a closed table, so it gets no history entry of its own.
            replaceEntryDroppingForward()
        } else {
            backStack += this.screen
            pushEntry()
        }
        this.screen = screen
        if (arriving != null) keepRejoinLink(arriving)
    }

    private fun closeTable(session: TableSession) {
        session.close()
        val room = (session as? GuestSession)?.takeIf { !it.released }?.roomCode ?: return
        // In a party the party screen offers the way back, and the address belongs to the party.
        if (party != null) return
        leftRoom = room
        Browser.clearHash()
    }

    /** Keeps the room's code in the address while a Guest is at a table, so a reload offers to rejoin it. */
    private fun keepRejoinLink(session: TableSession) {
        if (party != null) return
        (session as? GuestSession)?.roomCode?.let { Browser.setHash("join=$it") }
    }

    /** Asks before the table on screen is left; agreeing runs [then], or goes back one screen without it. */
    fun askToLeaveTable(then: (() -> Unit)? = null) {
        if (screen !is WebScreen.Table) {
            then?.invoke()
            return
        }
        afterLeaving = then
        confirmLeaveTable = true
    }

    fun leaveTable() {
        val then = afterLeaving
        afterLeaving = null
        if (then == null) {
            goBack()
        } else {
            confirmLeaveTable = false
            then()
        }
    }

    fun stayAtTable() {
        afterLeaving = null
        confirmLeaveTable = false
    }

    /**
     * Back from inside the app (a Back button, Escape, "Leave table"). It goes through the browser's
     * history when this app has an entry to go back to, so Back and Forward stay in step with it.
     */
    fun goBack() {
        if (entries.canGoBack) {
            Browser.historyBack()
            return
        }
        val before = screen
        back()
        if (screen != before) {
            // No entry of this app's to go back to, so this step becomes a new entry. Pushing it drops
            // the browser's Forward entries, matching the cleared forward stack.
            forwardStack.clear()
            pushEntry()
            entries.startHere()
        }
    }

    /** The browser moved to the history entry numbered [seq] (-1 for one this app didn't number). */
    fun onHistoryMoved(seq: Int) {
        if (seq < 0) {
            // A new entry the browser made itself (a #join or #turn link opened in this tab): number it;
            // the hashchange handler opens its screen.
            entries.push()
            replaceEntry()
            return
        }
        val steps = entries.moveTo(seq)
        if (steps == null) {
            // Left over from before a reload: the screens it led to are gone, so carry on from here.
            forwardStack.clear()
            entries.adopt()
            replaceEntry()
            return
        }
        // The browser's history menu can jump several entries at once: take that many steps, so the
        // screen shown is the one that entry was for. A live table still asks before it's left, and
        // that question ends the walk there.
        if (steps < 0) {
            for (i in 0 until -steps) {
                back()
                if (confirmLeaveTable) break
            }
        } else {
            repeat(steps) { forward() }
        }
    }

    /** One step back, as the browser's Back button asks. */
    private fun back() {
        if (screen is WebScreen.Table && !confirmLeaveTable) {
            askToLeaveTable()
            // Stay on this page in the browser's history until the player decides.
            pushEntry()
            tableOnScreen?.let { keepRejoinLink(it) }
            return
        }
        stayAtTable()
        val previous = backStack.removeLastOrNull() ?: WebScreen.Home
        if (previous == screen) return
        val leavingTable = (screen as? WebScreen.Table)?.session?.takeIf { previous !is WebScreen.Table }
        if (leavingTable != null) {
            closeTable(leavingTable)
            // A closed table can't come back with Forward.
            forwardStack.clear()
        } else {
            forwardStack += screen
        }
        if (previous !is WebScreen.Join) replacePendingGuestLink(null)
        screen = previous
    }

    /** One step forward again, as the browser's Forward button asks. */
    private fun forward() {
        val next = forwardStack.removeLastOrNull() ?: return
        backStack += screen
        if (next !is WebScreen.Join) replacePendingGuestLink(null)
        screen = next
    }

    fun toggleFavorite(id: String) {
        favorites = if (id in favorites) favorites - id else favorites + id
        WebPrefs.saveFavorites(favorites)
    }

    /** False when the browser doesn't store it; this tab still knows the game then. */
    fun saveBuiltGame(game: Ruleset): Boolean {
        builtGames = if (builtGames.any { it.id == game.id }) builtGames.map { if (it.id == game.id) game else it } else builtGames + game
        return WebPrefs.saveBuiltGames(builtGames)
    }

    fun deleteBuiltGame(game: Ruleset) {
        builtGames = builtGames.filterNot { it.id == game.id }
        WebPrefs.saveBuiltGames(builtGames)
    }

    /** Opens the glossary afresh, without the last visit's search. */
    fun openGlossary() {
        glossaryQuery = ""
        glossaryCategory = null
        open(WebScreen.Glossary)
    }

    fun openLobby(preset: PresetMetadata, ruleset: Ruleset, seatCount: Int? = null) {
        // The kind of a built game doesn't say which game it was, so only catalog games are remembered.
        if (!GameBuilder.isBuilt(preset.id)) {
            WebPrefs.pushRecent(preset.id)
            recents = WebPrefs.recents()
        }
        open(WebScreen.Lobby(preset, ruleset, seatCount = seatCount))
    }

    /** Deep links: `#join=ROOM`, `#rtc=OFFER`, `#turn=MCGT3:…`. */
    fun handleHash() {
        val hash = Browser.hash().removePrefix("#")
        if (hash.isBlank()) return
        val key = hash.substringBefore('=')
        val value = hash.substringAfter('=', "")
        // The rejoin link of the table on screen, not a new invite.
        if (key == "join" && value == (tableOnScreen as? GuestSession)?.roomCode) return
        when (key) {
            "join" -> askToLeaveTable { open(WebScreen.Join(roomCode = value.uppercase())) }
            "party" -> askToLeaveTable { open(WebScreen.Party(value.take(16).uppercase())) }
            "tv" -> askToLeaveTable { open(WebScreen.Tv(value.take(16).uppercase().ifBlank { null })) }
            "rtc" -> askToLeaveTable { open(WebScreen.Join(rtcOffer = value)) }
            "turn" -> openTurnCode(value)
        }
        Browser.clearHash()
        tableOnScreen?.let { keepRejoinLink(it) }
    }

    fun openTurnCode(raw: String) {
        val code = MessageTurnCodec.extractCode(raw)
        val packet = code?.let { runCatching { MessageTurnCodec.decode(it) }.getOrNull() }
        if (packet == null || !packet.verifySignature()) {
            notice = "That turn link is damaged or its signature doesn't check out."
            return
        }
        if (packet.isReply) {
            notice = "That's a reply code. Open it on the table that sent the turn."
            return
        }
        if (registry.getPreset(packet.presetId) == null) {
            notice = "That turn is for a game this version doesn't know."
            return
        }
        val session = runCatching { TurnGuestSession(profile, packet) }.getOrNull()
        if (session == null) {
            notice = "Couldn't rebuild that table from the turn code."
            return
        }
        // The host's next code is how a turn-code game goes on, so it opens without asking.
        val goesOn = (tableOnScreen as? TurnGuestSession)?.packet?.matchId == packet.matchId
        if (goesOn) open(WebScreen.Table(session)) else askToLeaveTable { open(WebScreen.Table(session)) }
    }
}

/** The bottom-bar (or side-rail) destinations; opening one starts a fresh Back history. */
val WebScreen.isTab: Boolean
    get() = this == WebScreen.Home || this == WebScreen.Browse || this == WebScreen.About || (this is WebScreen.Join && roomCode == null && rtcOffer == null)

/** Text for the browser tab, so the window list and screen readers say where the player is. */
fun WebScreen.pageTitle(uiLoc: String): String? = when (this) {
    WebScreen.Home -> null
    WebScreen.Browse -> GameplayLocalization.web("browseGames", uiLoc)
    WebScreen.Glossary, is WebScreen.GlossaryEntry -> AppStringsCatalog.forLocale(uiLoc).glossary
    WebScreen.Builder -> GameBuilder.text("title", uiLoc)
    is WebScreen.GameEditor -> game.displayName
    is WebScreen.Tutorial -> GameplayLocalization.web("tutorialFormat", uiLoc, GameBuilder.gameName(preset, ruleset, uiLoc))
    is WebScreen.Lobby -> GameplayLocalization.web("lobbyFormat", uiLoc, GameBuilder.gameName(preset, ruleset, uiLoc))
    is WebScreen.Join -> GameplayLocalization.web("joinATable", uiLoc)
    is WebScreen.Table -> GameplayLocalization.web("atTheTable", uiLoc)
    is WebScreen.Party, is WebScreen.Tv -> com.cardgames.core.catalog.GameplayLocalization.party("title", uiLoc)
    WebScreen.About -> GameplayLocalization.web("settings", uiLoc)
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
        app.startHistory()
        app.handleHash()
        onHashChange { app.handleHash() }
        onPopState { seq -> app.onHistoryMoved(seq) }
    }
    var fold by remember { mutableStateOf(Browser.foldInfo()) }
    LaunchedEffect(Unit) { Browser.onLayoutChange { fold = Browser.foldInfo() } }
    LaunchedEffect(app.screen, locale.code) {
        Browser.setDocumentTitle(app.screen.pageTitle(locale.code))
        Browser.setDocumentLanguage(locale.code, locale.isRtl)
    }
    val strings = remember(locale.code, catalogReady) { AppStringsCatalog.forLocale(locale.code) }
    var showLanguagePicker by remember { mutableStateOf(false) }

    LaunchedEffect(app.screen, app.party) {
        Browser.keepAwake(app.screen is WebScreen.Tv || (app.party != null && app.screen is WebScreen.Table))
    }

    // Closing or reloading the page ends the table, so the browser asks first.
    LaunchedEffect(app.screen is WebScreen.Table) {
        Browser.warnBeforeLeaving(app.screen is WebScreen.Table)
    }

    val density = LocalDensity.current
    val display = app.display
    CompositionLocalProvider(
        LocalAppLocale provides locale,
        LocalAppStrings provides strings,
        com.cardgames.app.ui.LocalShowDescriptions provides display.showDescriptions,
        com.cardgames.app.ui.LocalCatalogRevision provides catalogReady,
        LocalLayoutDirection provides if (locale.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
        // Browsers have no app-wide font size setting, so text size is chosen in Settings (WCAG 1.4.4).
        LocalDensity provides Density(density.density, density.fontScale * display.textScale)
    ) {
        CardGamesTheme(
            // A TV is watched in a dim room, so it is always dark.
            themeMode = if (app.screen is WebScreen.Tv) com.cardgames.app.data.AppThemeMode.DARK else display.themeMode,
            highContrast = display.highContrast ?: Browser.prefersMoreContrast(),
            reduceMotion = display.reduceMotion,
            feltTheme = display.felt,
            cardBackPattern = display.cardBack
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                ProvideWindowLayout(fold) {
                    val windowLayout = LocalWindowLayout.current
                    val wide = windowLayout.useNavigationRail
                    Box(
                        Modifier.fillMaxSize().onKeyEvent { event ->
                            // Escape goes back, as the browser's Back button does; dialogs and fields see it first.
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && app.canGoBack) {
                                app.goBack()
                                true
                            } else false
                        }
                    ) {
                        when (val screen = app.screen) {
                            WebScreen.Home -> WebShell(app, wide) {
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
                                    isExpandedWidth = windowLayout.useTwoPanes,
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
                                    onOpenGlossary = { app.openGlossary() },
                                    onOpenGameBuilder = { app.open(WebScreen.Builder) },
                                    onToggleFavorite = { app.toggleFavorite(it) }
                                )
                            }
                            // Browse caches its results by locale: rebuild it when that locale's catalog arrives.
                            WebScreen.Browse -> WebShell(app, wide) { androidx.compose.runtime.key(catalogReady) {
                                BrowseCatalogScreen(
                                    registry = app.registry,
                                    filterState = app.filter,
                                    favoritePresetIds = app.favorites,
                                    savedRulesets = emptyList(),
                                    recentPresetIds = app.recents,
                                    customGameNames = emptyMap(),
                                    currentLobbySeatCount = null,
                                    preferredSkin = app.skin,
                                    showPermanentFilterPane = windowLayout.widthClass >= WidthClass.EXPANDED,
                                    onUpdateFilter = { f -> app.filter = f(app.filter) },
                                    onClearFilters = { app.filter = app.filter.cleared() },
                                    onToggleFavorite = { app.toggleFavorite(it) },
                                    onSelectPreset = { p, r -> app.openLobby(p, r) }
                                )
                            } }
                            // The glossary caches its text by locale too, so it's rebuilt the same way.
                            WebScreen.Glossary -> androidx.compose.runtime.key(catalogReady) {
                                GlossaryIndexScreen(
                                    registry = app.registry,
                                    onOpenEntry = { app.open(WebScreen.GlossaryEntry(it)) },
                                    onBack = { app.open(WebScreen.Home) },
                                    query = app.glossaryQuery,
                                    onQueryChange = { app.glossaryQuery = it },
                                    selectedCategory = app.glossaryCategory,
                                    onCategoryChange = { app.glossaryCategory = it }
                                )
                            }
                            is WebScreen.GlossaryEntry -> androidx.compose.runtime.key(catalogReady) {
                                GlossaryDetailScreen(
                                    entryId = screen.id,
                                    registry = app.registry,
                                    preferredSkin = app.skin,
                                    onSelectPreset = { p, r -> app.openLobby(p, r) },
                                    onOpenRelatedTerm = { app.open(WebScreen.GlossaryEntry(it)) },
                                    onBack = { app.goBack() }
                                )
                            }
                            WebScreen.Builder -> androidx.compose.runtime.key(catalogReady) {
                                GameBuilderScreen(
                                    games = app.builtGames,
                                    onSave = { app.saveBuiltGame(it) },
                                    onDelete = { app.deleteBuiltGame(it) },
                                    onEdit = { app.open(WebScreen.GameEditor(it)) },
                                    onPlay = { p, r -> app.openLobby(p, r) },
                                    onBack = { app.goBack() }
                                )
                            }
                            is WebScreen.GameEditor -> androidx.compose.runtime.key(screen.game.id) {
                                GameEditorScreen(
                                    // Coming back from the lobby, the game is as it was last stored.
                                    game = app.builtGames.firstOrNull { it.id == screen.game.id } ?: screen.game,
                                    onSave = { app.saveBuiltGame(it) },
                                    onPlay = { p, r, seats -> app.openLobby(p, r, seats) },
                                    onBack = { app.goBack() }
                                )
                            }
                            is WebScreen.Tutorial -> TutorialWalkthroughScreen(
                                preset = screen.preset,
                                ruleset = screen.ruleset,
                                onBack = { app.goBack() },
                                onStartGuidedPractice = { p, r, overlay -> app.open(WebScreen.Lobby(p, r, overlay)) },
                                onOpenLobby = { p, r -> app.openLobby(p, r) }
                            )
                            is WebScreen.Lobby -> LobbyScreen(app, screen, locale.code)
                            is WebScreen.Join -> JoinScreen(app, screen, wide)
                            is WebScreen.Table -> TableScreen(app, screen.session, locale.code)
                            is WebScreen.Party -> PartyScreen(app, screen.code)
                            is WebScreen.Tv -> TvModeScreen(app, screen.tableCode)
                            WebScreen.About -> SettingsScreen(app, wide)
                        }
                        app.notice?.let { msg ->
                            AlertDialog(
                                onDismissRequest = { app.notice = null },
                                confirmButton = { TextButton(onClick = { app.notice = null }) { Text("OK") } },
                                text = { SelectableText { Text(GameplayLocalization.status(msg, locale.code)) } }
                            )
                        }
                        if (app.confirmLeaveTable) {
                            AlertDialog(
                                onDismissRequest = { app.stayAtTable() },
                                title = { Text(GameplayLocalization.web("leaveThisTable", locale.code)) },
                                text = { SelectableText { Text(GameplayLocalization.status(app.tableOnScreen?.leavingMeans().orEmpty(), locale.code)) } },
                                confirmButton = { TextButton(onClick = { app.leaveTable() }) { Text(GameplayLocalization.app("leaveTable", locale.code)) } },
                                dismissButton = { TextButton(onClick = { app.stayAtTable() }) { Text(GameplayLocalization.ui("stayAtTable", locale.code)) } }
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
}

@JsFun("(cb) => window.addEventListener('hashchange', () => cb())")
private external fun onHashChange(cb: () -> Unit)

@JsFun("(cb) => window.addEventListener('popstate', (e) => cb(e.state && typeof e.state.mcg === 'number' ? e.state.mcg : -1))")
private external fun onPopState(cb: (Int) -> Unit)
