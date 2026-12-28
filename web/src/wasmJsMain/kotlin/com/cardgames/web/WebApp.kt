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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import com.cardgames.app.ui.CardGlossaryDialog
import com.cardgames.app.ui.FullScreenOverlay
import com.cardgames.app.ui.GameBuilderScreen
import com.cardgames.app.ui.GameEditorScreen
import com.cardgames.app.ui.GameHistoryAndFactsDialog
import com.cardgames.app.ui.GameNightPickerSheet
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
import com.cardgames.app.ui.QuickStartGamePickerSheet
import com.cardgames.app.ui.TutorialWalkthroughScreen
import com.cardgames.app.ui.theme.CardGamesTheme
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.GlossaryCategory
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.LearnerOverlayConfig
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.model.Ruleset
import com.cardgames.core.model.RulesetCodec
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.navigation.BrowserHistory
import com.cardgames.core.navigation.ScreenHistory
import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.protocol.MessageTurnCodec
import com.cardgames.core.storage.PausedMatchSnapshot
import com.cardgames.core.tutorial.TutorialSessionController

sealed class WebScreen {
    data object Home : WebScreen()
    data object Browse : WebScreen()
    data object Glossary : WebScreen()
    data class GlossaryEntry(val id: String) : WebScreen()
    data class Tutorial(val preset: PresetMetadata, val ruleset: Ruleset) : WebScreen()
    /**
     * @param hosting the player chose to host, so the other Seats wait for people with the room code
     * @param seats how many Seats to start with, when the player already said
     * @param goesOnFrom the finished table this game follows. It stays open until this one starts, so
     * Back returns to it, and the people in its room come along.
     */
    data class Lobby(
        val preset: PresetMetadata,
        val ruleset: Ruleset,
        val hosting: Boolean = false,
        val seats: Int? = null,
        val goesOnFrom: HubSession? = null
    ) : WebScreen()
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

    /** The table that is open while this screen shows, and closes when the player moves on. */
    val table: TableSession?
        get() = when (this) {
            is Table -> session
            is Lobby -> goesOnFrom
            else -> null
        }
}

/** Help opened over a lobby or a table, which stays as it was underneath. */
sealed class WebHelp {
    data class Tutorial(val preset: PresetMetadata, val ruleset: Ruleset) : WebHelp()
    data class History(val preset: PresetMetadata, val ruleset: Ruleset) : WebHelp()
    data object Glossary : WebHelp()
}

/** App-wide state for this tab. Nothing here outlives the tab except what [WebPrefs] stores. */
class WebAppState {
    val registry = DefaultFamilyRegistry.create()
    var profile by mutableStateOf(WebPrefs.loadOrCreateProfile())
    var screen by mutableStateOf<WebScreen>(WebScreen.Home)
        private set
    /** Help shown over the screen; Back closes it first. */
    var help by mutableStateOf<WebHelp?>(null)
    /** Stored once its texts are here (see [WebApp]). */
    var languageTag by mutableStateOf(WebPrefs.languageTag)
    var favorites by mutableStateOf(WebPrefs.favorites())
    var recents by mutableStateOf(WebPrefs.recents())
    /** The Player's own games from the Game Builder. */
    var builtGames by mutableStateOf(WebPrefs.builtGames())
        private set
    /** Unfinished games to go on with, offered on the Play tab. */
    var pausedMatches by mutableStateOf(SavedMatches.all())
        private set
    var resumeError by mutableStateOf<String?>(null)
    var filter by mutableStateOf(BrowseFilterState())
    /** The player asked to host and went on to all the games, so the one they pick opens for hosting. */
    private var browsingToHost = false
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
    /** Set while this browser is a TV and asks whether to end the party that phones have joined. */
    var confirmEndParty by mutableStateOf(false)
        private set
    /** True while phones are in the party this TV runs. */
    var tvHasPlayers by mutableStateOf(false)
    /** What to do once the player agrees to leave the table or end the party; null goes back one screen. */
    private var afterLeaving: (() -> Unit)? = null
    /** The room of the online table this player last left, offered on the tabs so they can go back to it. */
    var leftRoom by mutableStateOf<String?>(null)

    /** The screens Back and Forward lead to, in step with the browser's own history. */
    private val history = ScreenHistory<WebScreen>(
        home = WebScreen.Home,
        browser = object : BrowserHistory {
            override fun push(entry: Int) = Browser.pushHistoryEntry(entry)
            override fun replace(entry: Int) = Browser.replaceHistoryEntry(entry)
            override fun go(steps: Int) = Browser.moveInHistory(steps)
        },
        firstEntry = ((Browser.nowMs() / 1000) % 2_000_000).toInt() * 1000,
        mayLeave = { from, to -> mayLeave(from, to) },
        onShow = { from, to -> onWentTo(from, to) }
    )

    /** Numbers the page's first history entry; call once at start. */
    fun startHistory() = history.start()
    val canGoBack: Boolean get() = screen != WebScreen.Home || help != null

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
        pendingSafetyCode = null
    }

    /** The code to compare with the host while [pendingGuestLink] waits for its Seat. */
    var pendingSafetyCode by mutableStateOf<String?>(null)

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

    /**
     * Shows [screen]. Tabs and the party have one place each: opening one that Back would reach goes
     * back to it, and one tab takes another's place, so Back from any tab leads to Play.
     */
    fun open(screen: WebScreen) {
        help = null
        val from = this.screen
        if (screen == from) return
        stay() // a question about leaving the old screen is settled
        // Any table that stops being shown is closed: its links don't outlive the screen.
        val closing = from.table?.takeIf { it !== screen.table }
        if (closing != null) closeTable(closing)
        if (screen is WebScreen.Table) {
            screen.session.records = PlayRecords
            TurnAlerts.follow(screen.session)
            leftRoom = null
            (screen.session as? HubSession)?.let {
                it.savedMatches = SavedMatches
                Browser.holdTable(it.controller.matchId)
            }
        }
        // Leaving Join, or opening a different invite, abandons the join attempt; a guest table that
        // opened from it already took the link.
        if (screen !is WebScreen.Join || from is WebScreen.Join) replacePendingGuestLink(null)
        val hasOnePlace = screen.isTab || screen is WebScreen.Party
        val takesItsPlace = closing != null ||
            (screen.isTab && from.showsTabs && from != WebScreen.Home) ||
            (screen is WebScreen.Party && from is WebScreen.Party)
        when {
            hasOnePlace && history.returnTo(screen) -> Unit
            takesItsPlace -> history.replace(screen)
            else -> history.push(screen)
        }
        this.screen = screen
        browsingToHost = false
        if (screen is WebScreen.Table) keepRejoinLink(screen.session)
    }

    private fun closeTable(session: TableSession) {
        session.recordLeaving()
        TurnAlerts.stopFollowing(session)
        session.close()
        if (session is HubSession) Browser.releaseTable(session.controller.matchId)
        history.forget { it.table === session }
        pausedMatches = SavedMatches.all()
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

    /**
     * Asks before the open table is left, when leaving loses something; agreeing runs [then], or goes
     * back one screen without it.
     */
    fun askToLeaveTable(then: (() -> Unit)? = null) {
        if (screen.table?.asksBeforeLeaving != true) {
            if (then != null) then() else goBack()
            return
        }
        afterLeaving = then
        confirmLeaveTable = true
    }

    /** Runs [then], which ends the party on this TV, once whoever holds the remote agrees if phones are in it. */
    fun askToEndParty(then: () -> Unit) {
        if (screen !is WebScreen.Tv || !tvHasPlayers) return then()
        afterLeaving = then
        confirmEndParty = true
    }

    /** The player agreed to leave the table, or to end the party on this TV. */
    fun leaveAnyway() {
        val then = afterLeaving
        if (then == null) {
            goBack()
        } else {
            stay()
            then()
        }
    }

    fun stay() {
        afterLeaving = null
        confirmLeaveTable = false
        confirmEndParty = false
    }

    /**
     * Back from inside the app (a Back button, Escape, "Leave table"). It goes through the browser's
     * history, so Back and Forward stay in step with it.
     */
    fun goBack() {
        if (help != null) help = null else history.goBack()
    }

    /** The browser moved to the history entry numbered [seq] (-1 for one this app didn't number). */
    fun onHistoryMoved(seq: Int) {
        // An entry the browser made itself is a #join or #turn link opened in this tab.
        linkWaiting = seq < 0
        history.onMoved(seq.takeIf { it >= 0 })
        if (linkWaiting) return
        // Each entry has an address of its own, from when it was made. Keep the way back in the current
        // one only while there is something to go back to.
        val party = party
        val guest = tableOnScreen as? GuestSession
        when {
            party != null -> Browser.setHash("party=${party.code}")
            guest != null -> keepRejoinLink(guest)
            else -> Browser.clearHash()
        }
    }

    private var linkWaiting = false

    /** The address changed. Going back to an entry changes it too, and must not open its old link again. */
    fun onAddressChanged() {
        if (!linkWaiting) return
        linkWaiting = false
        handleHash()
    }

    /** Asked before the browser's Back or Forward leaves a screen. Pressing again agrees. */
    private fun mayLeave(from: WebScreen, to: WebScreen): Boolean {
        if (help != null) {
            help = null
            return false
        }
        if (confirmLeaveTable || confirmEndParty) return true
        afterLeaving = null
        val table = from.table
        when {
            table != null && table !== to.table && table.asksBeforeLeaving -> confirmLeaveTable = true
            from is WebScreen.Tv && tvHasPlayers -> confirmEndParty = true
            else -> return true
        }
        return false
    }

    /** Back or Forward went from [from] to [to]. */
    private fun onWentTo(from: WebScreen, to: WebScreen) {
        stay()
        from.table?.takeIf { it !== to.table }?.let { closeTable(it) }
        if (to !is WebScreen.Join) replacePendingGuestLink(null)
        browsingToHost = false
        screen = to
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

    fun openLobby(preset: PresetMetadata, ruleset: Ruleset, hosting: Boolean = false, seats: Int? = null, goesOnFrom: HubSession? = null) {
        // The kind of a built game doesn't say which game it was, so only catalog games are remembered.
        if (!GameBuilder.isBuilt(preset.id)) {
            WebPrefs.pushRecent(preset.id)
            recents = WebPrefs.recents()
        }
        open(WebScreen.Lobby(preset, ruleset, hosting, seats, goesOnFrom))
    }

    /** Opens all the games, from a picker that was for hosting a table ([toHost]) or for playing AI. */
    fun browseAll(toHost: Boolean) {
        open(WebScreen.Browse)
        browsingToHost = toHost
    }

    fun openLobbyFromBrowse(preset: PresetMetadata, ruleset: Ruleset) = openLobby(preset, ruleset, hosting = browsingToHost)

    /** The Hub picked another game after a Deal: the people in the room come along to its lobby. */
    fun openNextGame(from: HubSession, preset: PresetMetadata, ruleset: Ruleset) {
        when {
            // The TV gives everyone in the party the way to the next table.
            party != null && from.isMatchOver -> openLobby(preset, ruleset)
            party != null || from.hasDirectGuests -> askToLeaveTable { openLobby(preset, ruleset) }
            else -> openLobby(preset, ruleset, goesOnFrom = from)
        }
    }

    /** Starts the tutorial's practice game at once: this player against AI, with the coach's hints. */
    fun startPractice(preset: PresetMetadata, ruleset: Ruleset, overlay: LearnerOverlayConfig) {
        val controller = TutorialSessionController(preset).createGuidedPracticeController(
            localDisplayName = profile.displayName,
            localPeerId = profile.publicKeyHex,
            ruleset = ruleset
        )
        val session = HubSession(profile, registry, preset, controller, mapOf(0 to ConnectionKind.PASS_AND_PLAY))
        session.learnerOverlay = overlay
        session.coaches = true
        open(WebScreen.Table(session))
    }

    /** Goes on with a saved game, from where it was left. */
    fun resumeMatch(match: PausedMatchSnapshot) {
        if (match.hosted == null) return openSaved(match)
        // Two tabs hosting one table would fight over its room and its Players.
        Browser.holdTable(match.matchId) { isOurs ->
            if ((tableOnScreen as? HubSession)?.controller?.matchId == match.matchId) return@holdTable
            if (!isOurs) {
                resumeError = "This game is already open in another tab."
                return@holdTable
            }
            // Another tab may have played on, or to the end, since this one listed the match.
            val latest = SavedMatches.find(match.matchId)
            if (latest != null) openSaved(latest) else {
                Browser.releaseTable(match.matchId)
                pausedMatches = SavedMatches.all()
            }
        }
    }

    private fun openSaved(match: PausedMatchSnapshot) {
        val controller = runCatching {
            val preset = requireNotNull(registry.getPreset(match.presetId))
            TableMatchController.fromPausedSnapshot(match, preset, RulesetCodec.fromShareCode(match.rulesetCode))
        }.getOrNull()
        if (controller == null) {
            Browser.releaseTable(match.matchId)
            resumeError = "Could not restore saved match: its move history isn't supported by this version."
            return
        }
        resumeError = null
        val kind = if (match.playMode == PlayMode.SPLIT_TABLE) ConnectionKind.SPLIT_TABLE else ConnectionKind.localDefaultFor(controller.preset.playTempo)
        val connections = match.hosted?.seats?.associate { it.seatIndex to it.connection }
            ?: controller.seats.filter { !it.isAi }.associate { it.seatIndex to kind }
        val session = HubSession(profile, registry, controller.preset, controller, connections)
        session.coaches = match.matchId.startsWith(TutorialSessionController.PRACTICE_MATCH_PREFIX)
        match.hosted?.let { session.returnTo(it) }
        open(WebScreen.Table(session))
        // The party's TV and phones find the table again through the party.
        if (match.hosted != null) party?.takeIf { it.isHost }?.hostTable(session)
    }

    fun deleteSavedMatch(matchId: String) {
        SavedMatches.remove(matchId)
        pausedMatches = SavedMatches.all()
    }

    /** Deep links: `#join=ROOM`, `#rtc=OFFER`, `#turn=MCGT3:…`. */
    fun handleHash() {
        val hash = Browser.hash().removePrefix("#")
        if (hash.isBlank()) return
        val key = hash.substringBefore('=')
        val value = hash.substringAfter('=', "")
        // The rejoin link of the table on screen, not a new invite.
        if (key == "join" && value == (tableOnScreen as? GuestSession)?.roomCode) return
        if (key == "party" && value == party?.code) return
        // Cleared before the screen opens, so that coming back to this entry doesn't open it again.
        Browser.clearHash()
        when (key) {
            "join" -> askToMoveOn { open(WebScreen.Join(roomCode = value.uppercase())) }
            "party" -> askToMoveOn { open(WebScreen.Party(value.take(16).uppercase())) }
            "tv" -> askToMoveOn { open(WebScreen.Tv(value.take(16).uppercase().ifBlank { null })) }
            "rtc" -> askToMoveOn { open(WebScreen.Join(rtcOffer = value)) }
            "turn" -> openTurnCode(value)
        }
        tableOnScreen?.let { keepRejoinLink(it) }
    }

    /** A link opens its screen once the player agrees to give up what is on this one. */
    private fun askToMoveOn(then: () -> Unit) {
        if (screen is WebScreen.Tv) askToEndParty(then) else askToLeaveTable(then)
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
        if (goesOn) open(WebScreen.Table(session)) else askToMoveOn { open(WebScreen.Table(session)) }
    }
}

/** Screens with the bottom bar (or side rail) of tabs. */
val WebScreen.showsTabs: Boolean get() = isTab || this is WebScreen.Join

/** The bottom-bar (or side-rail) destinations. */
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
    var shownLanguage by remember { mutableStateOf(app.languageTag) }
    LaunchedEffect(app.languageTag) {
        val arrived = CatalogLoader.ensureLocale(locale.code)
        if (app.languageTag != shownLanguage) {
            if (!arrived) {
                // Without its texts the choice would show English, so stay with the language that is here.
                app.languageTag = shownLanguage
                app.notice = "That language isn't on this device yet. Connect to the internet and choose it again."
                return@LaunchedEffect
            }
            shownLanguage = app.languageTag
            WebPrefs.languageTag = shownLanguage
        }
        catalogReady++
    }
    // Lessons follow once the game is there. Opening one asks again, in case they didn't arrive the first time.
    val lessonOpen = app.screen is WebScreen.Tutorial || app.help is WebHelp.Tutorial
    LaunchedEffect(locale.code, lessonOpen) {
        if (CatalogLoader.ensureLessons(locale.code)) catalogReady++
    }
    LaunchedEffect(Unit) { OfflineCopy.follow() }
    KeepFontsFor(locale.code, catalogReady)
    LaunchedEffect(Unit) {
        app.startHistory()
        app.handleHash()
        onHashChange { app.onAddressChanged() }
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

    // Closing or reloading the page ends a table that isn't saved, stops one that others are playing at, or
    // ends the party on this TV, so the browser asks first.
    val costsSomething = app.screen.table?.asksBeforeLeaving == true || app.tvHasPlayers
    LaunchedEffect(costsSomething) { Browser.warnBeforeLeaving(costsSomething) }
    // Each tab keeps its place in its list while another screen is open.
    val places = rememberSaveableStateHolder()
    var quickStart by remember { mutableStateOf<PlayMode?>(null) }
    var showGameNight by remember { mutableStateOf(false) }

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
                            WebScreen.Home -> WebShell(app, wide) { places.SaveableStateProvider("play") {
                                PlayHomeScreen(
                                    registry = app.registry,
                                    profile = app.profile,
                                    favoritePresetIds = app.favorites,
                                    pausedMatches = app.pausedMatches,
                                    recentPresetIds = app.recents,
                                    customGameNames = emptyMap(),
                                    currentLobbySeatCount = null,
                                    hasActiveNotification = false,
                                    preferredSkin = app.skin,
                                    isExpandedWidth = windowLayout.useTwoPanes,
                                    onResumePausedMatch = { app.resumeMatch(it) },
                                    onDeletePausedMatch = { app.deleteSavedMatch(it) },
                                    pausedMatchRestoreError = app.resumeError,
                                    onDismissPausedMatchRestoreError = { app.resumeError = null },
                                    onOpenHostPicker = { quickStart = PlayMode.WEBRTC_P2P },
                                    onOpenJoinLobby = { app.open(WebScreen.Join()) },
                                    onOpenAiPicker = { quickStart = PlayMode.SOLO_AI },
                                    onOpenGameNightPicker = { showGameNight = true },
                                    onSurpriseMe = {
                                        val p = app.registry.allPresets().random()
                                        app.openLobby(p, p.defaultRuleset)
                                    },
                                    onOpenBrowseFamily = { family ->
                                        places.removeState("browse") // another list, from its top
                                        app.filter = BrowseFilterState(selectedFamilyId = family)
                                        app.open(WebScreen.Browse)
                                    },
                                    onOpenBrowseForLobby = { app.open(WebScreen.Browse) },
                                    onOpenProfileTab = { app.open(WebScreen.About) },
                                    onOpenLanguagePicker = { showLanguagePicker = true },
                                    onSelectPreset = { p, r -> app.openLobby(p, r) },
                                    onOpenTutorial = { p, r -> app.open(WebScreen.Tutorial(p, r)) },
                                    onOpenGlossary = {
                                        places.removeState("glossary")
                                        app.openGlossary()
                                    },
                                    onOpenGameBuilder = { app.open(WebScreen.Builder) },
                                    onToggleFavorite = { app.toggleFavorite(it) }
                                )
                            } }
                            // Browse caches its results by locale: rebuild it when that locale's catalog arrives.
                            WebScreen.Browse -> WebShell(app, wide) { places.SaveableStateProvider("browse") { androidx.compose.runtime.key(catalogReady) {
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
                                    onSelectPreset = { p, r -> app.openLobbyFromBrowse(p, r) }
                                )
                            } } }
                            // The glossary caches its text by locale too, so it's rebuilt the same way.
                            WebScreen.Glossary -> places.SaveableStateProvider("glossary") { androidx.compose.runtime.key(catalogReady) {
                                GlossaryIndexScreen(
                                    registry = app.registry,
                                    onOpenEntry = { app.open(WebScreen.GlossaryEntry(it)) },
                                    onBack = { app.open(WebScreen.Home) },
                                    query = app.glossaryQuery,
                                    onQueryChange = { app.glossaryQuery = it },
                                    selectedCategory = app.glossaryCategory,
                                    onCategoryChange = { app.glossaryCategory = it }
                                )
                            } }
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
                                    onPlay = { p, r, seats -> app.openLobby(p, r, seats = seats) },
                                    onBack = { app.goBack() }
                                )
                            }
                            is WebScreen.Tutorial -> TutorialWalkthroughScreen(
                                preset = screen.preset,
                                ruleset = screen.ruleset,
                                onBack = { app.goBack() },
                                onStartGuidedPractice = { p, r, overlay -> app.startPractice(p, r, overlay) },
                                onOpenLobby = { p, r -> app.openLobby(p, r) }
                            )
                            is WebScreen.Lobby -> androidx.compose.runtime.key(screen) { LobbyScreen(app, screen, locale.code) }
                            is WebScreen.Join -> places.SaveableStateProvider("join") { JoinScreen(app, screen, wide) }
                            is WebScreen.Table -> TableScreen(app, screen.session, locale.code)
                            is WebScreen.Party -> PartyScreen(app, screen.code)
                            is WebScreen.Tv -> TvModeScreen(app, screen.tableCode)
                            WebScreen.About -> places.SaveableStateProvider("settings") { SettingsScreen(app, wide) }
                        }
                        app.help?.let { HelpOverScreen(app, it) }
                        quickStart?.let { mode ->
                            val toHost = mode != PlayMode.SOLO_AI
                            QuickStartGamePickerSheet(
                                targetMode = mode,
                                registry = app.registry,
                                favoritePresetIds = app.favorites,
                                recentPresetIds = app.recents,
                                customGameNames = emptyMap(),
                                preferredSkin = app.skin,
                                onSelectPreset = { p, r, _ -> app.openLobby(p, r, hosting = toHost) },
                                onBrowseAll = { app.browseAll(toHost) },
                                onDismiss = { quickStart = null }
                            )
                        }
                        if (showGameNight) {
                            GameNightPickerSheet(
                                registry = app.registry,
                                favoritePresetIds = app.favorites,
                                customGameNames = emptyMap(),
                                preferredSkin = app.skin,
                                onToggleFavorite = { app.toggleFavorite(it) },
                                onSelectPreset = { p, r, players -> app.openLobby(p, r, seats = players) },
                                onDismiss = { showGameNight = false }
                            )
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
                                onDismissRequest = { app.stay() },
                                title = { Text(GameplayLocalization.web("leaveThisTable", locale.code)) },
                                text = { SelectableText { Text(GameplayLocalization.status(app.screen.table?.leavingMeans().orEmpty(), locale.code)) } },
                                confirmButton = { TextButton(onClick = { app.leaveAnyway() }) { Text(GameplayLocalization.app("leaveTable", locale.code)) } },
                                dismissButton = { TextButton(onClick = { app.stay() }) { Text(GameplayLocalization.ui("stayAtTable", locale.code)) } }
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

/** A tutorial, a game's history or the glossary over the lobby or table that opened it. */
@androidx.compose.runtime.Composable
private fun HelpOverScreen(app: WebAppState, help: WebHelp) {
    val close = { app.help = null }
    when (help) {
        is WebHelp.Tutorial -> {
            // A practice game would take the place of a running table, or leave people waiting in a room.
            val canPractise = app.screen.table == null && app.party == null
            FullScreenOverlay(onDismiss = close) {
                TutorialWalkthroughScreen(
                    preset = help.preset,
                    ruleset = help.ruleset,
                    onBack = close,
                    onStartGuidedPractice = if (canPractise) ({ p, r, overlay -> app.startPractice(p, r, overlay) }) else null,
                    onOpenLobby = null
                )
            }
        }
        is WebHelp.History -> GameHistoryAndFactsDialog(
            preset = help.preset,
            ruleset = help.ruleset,
            onOpenTutorial = { app.help = WebHelp.Tutorial(help.preset, help.ruleset) },
            onOpenGlossary = { app.help = WebHelp.Glossary },
            onDismiss = close
        )
        WebHelp.Glossary -> CardGlossaryDialog(onDismiss = close)
    }
}

@JsFun("(cb) => window.addEventListener('hashchange', () => cb())")
private external fun onHashChange(cb: () -> Unit)

@JsFun("(cb) => window.addEventListener('popstate', (e) => cb(e.state && typeof e.state.mcg === 'number' ? e.state.mcg : -1))")
private external fun onPopState(cb: (Int) -> Unit)
