package com.cardgames.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.cardgames.app.ui.AccessibleSwitchRow
import com.cardgames.app.ui.AiPaceField
import com.cardgames.app.ui.AppStringsCatalog
import com.cardgames.app.ui.AppearanceSettings
import com.cardgames.app.ui.ChoiceField
import com.cardgames.app.ui.ExpandableSettingsGroup
import com.cardgames.app.ui.HouseRulesGroup
import com.cardgames.app.ui.LobbyStartBar
import com.cardgames.app.ui.NumberStepper
import com.cardgames.app.ui.PlayRecordCard
import com.cardgames.app.ui.QuickStartGamePickerSheet
import com.cardgames.app.ui.SeatRosterRow
import com.cardgames.app.ui.SelectableText
import com.cardgames.app.ui.SettingsGroup
import com.cardgames.app.ui.TurnTimerField
import com.cardgames.app.ui.AppIcons
import com.cardgames.app.ui.LanguageSettings
import com.cardgames.app.ui.LocalAppLocale
import com.cardgames.app.ui.LocalAppStrings
import com.cardgames.app.ui.connectionBucketLabel
import com.cardgames.app.ui.connectionLabel
import com.cardgames.app.ui.spokenAsText
import com.cardgames.app.ui.widthForTextScale
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.ProjectLinks
import com.cardgames.core.model.RegionalSuitSkin
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.AdaptiveTableScreen
import com.cardgames.app.ui.QrCodeView
import com.cardgames.core.protocol.MessageTurnCodec
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.games.AiSkill
import com.cardgames.core.model.BotIdentityCatalog
import com.cardgames.core.model.InviteLinkCodec
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.ClientPlatform
import com.cardgames.core.multiplayer.ConnectionBucket
import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.multiplayer.SeatConnectionPolicy
import com.cardgames.core.protocol.TableMessage
import com.cardgames.web.net.BluetoothLink
import com.cardgames.web.net.LinkListener
import com.cardgames.web.net.PeerLink
import com.cardgames.web.net.RelayLink
import com.cardgames.web.net.RtcLink
import kotlinx.coroutines.delay
import kotlin.random.Random

/** Connections a browser Hub can offer for a Seat in a game of this tempo. */
fun hubConnectionsFor(tempo: com.cardgames.core.model.PlayTempo): List<ConnectionKind> =
    ConnectionKind.availableOn(ClientPlatform.BROWSER, tempo).filter { kind ->
        when (kind) {
            // A browser can't run the Wi-Fi web server; it joins an Android Browser Host instead.
            ConnectionKind.WIFI_BROWSER_HOST -> false
            // Turn transfer by sound needs a long code to fit the acoustic frame budget; Android only for now.
            ConnectionKind.AUDIO_MODEM -> false
            ConnectionKind.NFC_TAP -> nfcAvailable()
            else -> true
        }
    }

private data class ShellTab(val label: (localeTag: String) -> String, val icon: ImageVector, val target: WebScreen, val isSelected: (WebScreen) -> Boolean)

private val shellTabs = listOf(
    ShellTab({ AppStringsCatalog.forLocale(it).navPlay }, Icons.Filled.Home, WebScreen.Home) { it == WebScreen.Home },
    ShellTab({ AppStringsCatalog.forLocale(it).navBrowse }, Icons.Filled.Search, WebScreen.Browse) { it == WebScreen.Browse },
    ShellTab({ AppStringsCatalog.forLocale(it).joinTable }, AppIcons.Link, WebScreen.Join()) { it is WebScreen.Join },
    ShellTab({ GameplayLocalization.web("settings", it) }, Icons.Filled.Settings, WebScreen.About) { it == WebScreen.About }
)

/**
 * The app's main destinations: a bottom bar on phones and a side rail on wide windows, so content
 * keeps its full height on a laptop. [wide] follows the window as it's resized.
 */
@Composable
fun WebShell(app: WebAppState, wide: Boolean, content: @Composable () -> Unit) {
    if (wide) {
        Row(Modifier.fillMaxSize()) {
            NavigationRail(
                // Wider at large text sizes so the labels aren't cut off.
                modifier = Modifier.fillMaxHeight().width(widthForTextScale(80.dp, maxGrowth = 1.5f)),
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Spacer(Modifier.height(12.dp))
                shellTabs.forEach { tab ->
                    NavigationRailItem(
                        selected = tab.isSelected(app.screen),
                        onClick = { app.open(tab.target) },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.label(LocalAppLocale.current.code)) },
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
            }
            VerticalDivider()
            Column(Modifier.weight(1f).fillMaxHeight()) {
                ReturnBar(app)
                OfflineBar(app)
                Box(Modifier.weight(1f)) { content() }
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            ReturnBar(app)
            OfflineBar(app)
            Box(Modifier.weight(1f)) { content() }
            NavigationBar {
                shellTabs.forEach { tab ->
                    NavigationBarItem(
                        selected = tab.isSelected(app.screen),
                        onClick = { app.open(tab.target) },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.label(LocalAppLocale.current.code)) }
                    )
                }
            }
        }
    }
}

/** On every tab, the way back to the TV party this phone is in, or to the online table it just left. */
@Composable
private fun ReturnBar(app: WebAppState) {
    val party = app.party
    val room = app.leftRoom
    if (party == null && room == null) return
    val uiLoc = LocalAppLocale.current.code
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                if (party != null) GameplayLocalization.web("inTvPartyFormat", uiLoc, party.code) else GameplayLocalization.web("youLeftRoomFormat", uiLoc, room),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            if (party != null) {
                TextButton(onClick = { app.open(WebScreen.Party()) }) { Text(GameplayLocalization.web("returnToParty", uiLoc)) }
            } else {
                TextButton(onClick = { app.open(WebScreen.Join(roomCode = room)) }) { Text(GameplayLocalization.ui("rejoinRoom", uiLoc)) }
                TextButton(onClick = { app.leftRoom = null }) { Text(GameplayLocalization.web("dismiss", uiLoc)) }
            }
        }
    }
}

/**
 * A readable column with a heading that screen readers can jump to, and a labelled Back button.
 * [bottomBar] stays in view under the scrolling content.
 */
@Composable
private fun Page(
    title: String,
    onBack: (() -> Unit)?,
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = GameplayLocalization.app("back", uiLoc))
                        }
                    }
                    SelectableText(Modifier.weight(1f)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                }
                content()
                Spacer(Modifier.height(16.dp))
            }
        }
        bottomBar?.invoke()
    }
}

// ---- Lobby: per-Seat connections ------------------------------------------------------------

private class LobbySeat(name: String, isAi: Boolean, kind: ConnectionKind?) {
    var name by mutableStateOf(name)
    var isAi by mutableStateOf(isAi)
    var kind by mutableStateOf(kind)
    /** The Player this Seat is kept for: a TV party's member, or someone from the last game. */
    var playerId: String? = null
}

@Composable
private fun HelpButton(label: String, icon: ImageVector, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LobbyScreen(app: WebAppState, screen: WebScreen.Lobby, localeCode: String) {
    val preset = screen.preset
    var ruleset by remember(screen) { mutableStateOf(screen.ruleset) }
    val tempo = preset.playTempo
    val options = remember(tempo) { hubConnectionsFor(tempo) }
    val onThisScreen = ConnectionKind.localDefaultFor(tempo)
    val lastTable = screen.goesOnFrom
    // The people who shared this screen in the last game share it again.
    val sharing = remember { lastTable?.otherLocalPlayers().orEmpty().take(preset.maxPlayers - 1) }
    val firstGuestSeat = 1 + sharing.size
    var seatCount by remember {
        val start = maxOf(screen.seats ?: preset.recommendedPlayers.minOrNull() ?: preset.minPlayers, firstGuestSeat)
        mutableStateOf(start.coerceIn(preset.minPlayers, preset.maxPlayers))
    }
    var aiSkill by remember { mutableStateOf(WebPrefs.aiSkill) }
    val seats = remember { mutableStateListOf<LobbySeat>() }
    while (seats.size < seatCount) {
        val i = seats.size
        seats += when {
            i == 0 -> LobbySeat(app.profile.displayName, false, onThisScreen)
            i < firstGuestSeat -> LobbySeat(sharing[i - 1], false, onThisScreen)
            // Hosting means playing with people: each Seat waits for whoever joins with the room code.
            screen.hosting && ConnectionKind.RELAY_ROOM_CODE in options ->
                LobbySeat(GameplayLocalization.ui("playerNumberFormat", localeCode, i + 1), false, ConnectionKind.RELAY_ROOM_CODE)
            else -> LobbySeat(BotIdentityCatalog.nextRandomBotName(seats.map { it.name }.toSet()), true, null)
        }
    }
    while (seats.size > seatCount) seats.removeAt(seats.lastIndex)

    // The last table's room stays open while the next game is set up.
    if (lastTable != null) {
        LaunchedEffect(lastTable) {
            while (true) {
                delay(1000)
                lastTable.onTick()
            }
        }
    }

    // Hosting a TV party, or the next game in the same room: everyone there gets a Seat, and people who
    // join meanwhile are added.
    val guests = app.party?.takeIf { it.isHost }?.guests
        ?: lastTable?.roomPlayers()?.map { (key, name) -> PartyMember.Guest(name, key) }
    LaunchedEffect(guests) {
        if (guests == null) return@LaunchedEffect
        val seated = guests.take(preset.maxPlayers - firstGuestSeat)
        if (seatCount < firstGuestSeat + seated.size) seatCount = firstGuestSeat + seated.size
        while (seats.size < seatCount) seats += LobbySeat("", true, null)
        for (i in firstGuestSeat until seats.size) {
            val seat = seats[i]
            val guest = seated.getOrNull(i - firstGuestSeat)
            if (guest != null) {
                seat.isAi = false
                seat.kind = ConnectionKind.RELAY_ROOM_CODE
                seat.name = guest.name
                seat.playerId = guest.playerId
            } else if (seat.playerId != null || seat.name.isEmpty()) {
                seat.isAi = true
                seat.kind = null
                seat.name = BotIdentityCatalog.nextRandomBotName(seats.map { it.name }.toSet())
                seat.playerId = null
            }
        }
    }

    val connections = seats.withIndex().filter { !it.value.isAi && it.value.kind != null }.associate { it.index to it.value.kind!! }
    val problems = SeatConnectionPolicy.validate(
        humanSeats = seats.withIndex().filter { !it.value.isAi }.map { it.index }.toSet(),
        aiSeats = seats.withIndex().filter { it.value.isAi }.map { it.index }.toSet(),
        connections = connections,
        tempo = tempo
    ).map { it.message }

    // Rules review: blocking problems stop the table; warnings say how a rule tilts the game.
    val ruleAdvice = remember(preset, ruleset, seatCount, localeCode) {
        com.cardgames.core.model.HouseRuleAdvisor.review(preset, ruleset, seatCount, localeCode)
    }

    val blockedRules = ruleAdvice.filter { it.blocking }
    val ruleWarnings = ruleAdvice.filterNot { it.blocking }
    val strings = LocalAppStrings.current
    Page(
        com.cardgames.core.catalog.GameBuilder.gameName(preset, ruleset, localeCode),
        onBack = { app.goBack() },
        bottomBar = {
            LobbyStartBar(
                label = strings.startTable,
                enabled = problems.isEmpty() && blockedRules.isEmpty(),
                problems = blockedRules.map { it.message } + problems,
                onStart = {
                    // Seat 1 is this browser's own Player, unless a Bot was put there.
                    seats.first().takeIf { !it.isAi }?.let { me ->
                        app.profile = app.profile.copy(displayName = BotIdentityCatalog.sanitizeHumanName(me.name, "Player"))
                        WebPrefs.saveProfile(app.profile)
                    }
                    startHub(app, screen.copy(ruleset = ruleset), seats.mapIndexed { i, s -> Triple(i, s, connections[i]) }, aiSkill)
                }
            )
        }
    ) {
        SelectableText {
            Text(
                com.cardgames.core.catalog.CatalogLocalizationRegistry.resolvePreset(preset.id, localeCode)?.summary ?: preset.summary,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HelpButton(strings.tutorial, AppIcons.School) { app.help = WebHelp.Tutorial(preset, ruleset) }
            HelpButton(strings.historyAndFacts, AppIcons.HistoryEdu) { app.help = WebHelp.History(preset, ruleset) }
            HelpButton(strings.glossary, AppIcons.MenuBook) { app.help = WebHelp.Glossary }
        }
        guests?.drop((seatCount - firstGuestSeat).coerceAtLeast(0))?.takeIf { it.isNotEmpty() }?.let { left ->
            SelectableText {
                Text(
                    com.cardgames.core.catalog.GameplayLocalization.party("sittingOutFormat", localeCode, left.joinToString { it.name }),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        SettingsGroup(
            title = strings.playersFilter,
            icon = AppIcons.Groups,
            description = GameplayLocalization.web("pickHowEachHuman", localeCode)
        ) {
            NumberStepper(
                label = strings.tableSeats,
                value = seatCount,
                range = preset.minPlayers..preset.maxPlayers,
                onChange = { seatCount = it },
                decreaseLabel = GameplayLocalization.ui("fewerPlayers", localeCode),
                increaseLabel = GameplayLocalization.ui("morePlayers", localeCode)
            )
            if (seats.any { it.isAi }) {
                NumberStepper(
                    label = GameplayLocalization.ui("aiSkillLabel", localeCode),
                    value = aiSkill,
                    range = AiSkill.LEVELS,
                    onChange = { aiSkill = it; WebPrefs.aiSkill = it },
                    decreaseLabel = GameplayLocalization.ui("aiEasier", localeCode),
                    increaseLabel = GameplayLocalization.ui("aiHarder", localeCode),
                    description = GameplayLocalization.ui("aiSkillHint", localeCode)
                )
            }
            seats.forEachIndexed { index, seat ->
                SeatRosterRow(
                    seatIndex = index,
                    name = seat.name,
                    isAi = seat.isAi,
                    isHost = index == 0,
                    onNameChange = { seat.name = it.take(24) },
                    onShuffleBotName = { seat.name = BotIdentityCatalog.nextRandomBotName(seats.map { it.name }.toSet()) },
                    onSetAi = { ai ->
                        if (ai != seat.isAi) {
                            seat.isAi = ai
                            seat.kind = if (ai) null else (seat.kind ?: onThisScreen)
                            seat.name = when {
                                ai -> BotIdentityCatalog.nextRandomBotName(seats.map { it.name }.toSet())
                                index == 0 -> app.profile.displayName
                                else -> GameplayLocalization.ui("playerNumberFormat", localeCode, index + 1)
                            }
                        }
                    },
                    below = if (!seat.isAi) {
                        { ConnectionPicker(seat.kind, options, tempo) { seat.kind = it } }
                    } else null
                )
            }
        }
        if (tempo == com.cardgames.core.model.PlayTempo.TURN_BASED) {
            SettingsGroup(title = GameplayLocalization.ui("tableOptions", localeCode), icon = AppIcons.Schedule) {
                TurnTimerField(
                    ruleset = ruleset,
                    onRulesetChange = { ruleset = it },
                    description = GameplayLocalization.web("whenALivePlayers", localeCode)
                )
            }
        }
        HouseRulesGroup(preset = preset, ruleset = ruleset, onRulesetChange = { ruleset = it })
        if (ruleWarnings.isNotEmpty()) {
            SelectableText {
                Column(
                    Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(GameplayLocalization.text("ruleAdvice", "warningsHeading", localeCode), fontWeight = FontWeight.SemiBold)
                    ruleWarnings.forEach { Text("• ${it.message}", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        com.cardgames.app.ui.GameBalanceCard(preset = preset, ruleset = ruleset, onRulesetChange = { ruleset = it })
    }
}

private fun startHub(app: WebAppState, screen: WebScreen.Lobby, seats: List<Triple<Int, LobbySeat, ConnectionKind?>>, aiSkill: Int) {
    val me = app.profile.publicKeyHex
    val built = seats.map { (i, s, kind) ->
        Seat(
            seatIndex = i,
            peerId = if (i == 0 && kind?.isLocal == true) me else "seat-$i",
            displayName = if (s.isAi) s.name else BotIdentityCatalog.sanitizeHumanName(s.name, "Player ${i + 1}"),
            isAi = s.isAi,
            // Also for people's Seats: a Bot plays on there when somebody leaves.
            aiDifficultyTier = aiSkill,
            aiRunnerPeerId = if (s.isAi) me else null,
            playChips = screen.ruleset.startingPlayChips
        )
    }
    val connections = seats.mapNotNull { (i, _, kind) -> kind?.let { i to it } }.toMap()
    var seed = 0L
    while (seed == 0L) seed = Random.nextLong()
    val controller = TableMatchController(
        matchId = "mcg-${Random.nextLong().toULong().toString(16).take(8)}",
        preset = screen.preset,
        ruleset = screen.ruleset,
        playMode = HubSession.playModeFor(connections),
        seats = built,
        explicitInitialSeed = seed
    )
    val session = HubSession(app.profile, app.registry, screen.preset, controller, connections)
    val inRoom = connections.values.any { it == ConnectionKind.RELAY_ROOM_CODE }
    // Taken over before the last table closes, or its room would close with it.
    val goesOn = screen.goesOnFrom?.takeIf { inRoom }?.also { session.takeOverRoom(it) } != null
    app.open(WebScreen.Table(session))
    val party = app.party?.takeIf { it.isHost }
    if (party != null) {
        seats.forEach { (i, s, kind) -> if (kind == ConnectionKind.RELAY_ROOM_CODE) s.playerId?.let { session.reserveSeat(i, it) } }
        party.hostTable(session)
        return
    }
    if (goesOn) {
        seats.forEach { (i, s, kind) -> if (kind == ConnectionKind.RELAY_ROOM_CODE) s.playerId?.let { session.reserveSeat(i, it) } }
        session.seatRoomPlayers()
    }
    // Whoever hasn't joined yet needs an invite.
    if (if (goesOn) session.waitsForPlayers else connections.values.any { !it.isLocal }) session.showConnections = true
}

@Composable
fun ConnectionPicker(current: ConnectionKind?, options: List<ConnectionKind>, tempo: com.cardgames.core.model.PlayTempo, onPick: (ConnectionKind) -> Unit) {
    val uiLoc = LocalAppLocale.current.code
    val ordered = remember(options) { ConnectionBucket.entries.flatMap { bucket -> options.filter { it.bucket == bucket } } }
    ChoiceField(
        label = GameplayLocalization.ui("connectionLabel", LocalAppLocale.current.code),
        options = ordered,
        selected = current,
        optionLabel = { kind -> kind?.let { "${connectionBucketLabel(it.bucket, uiLoc)}: ${connectionLabel(it, uiLoc)}" } ?: GameplayLocalization.web("chooseAConnection", uiLoc) },
        optionDescription = { if (it != null && it.isLatencySensitiveIn(tempo)) GameplayLocalization.web("latencySensitiveTheHost", uiLoc) else null },
        optionGroup = { kind -> kind?.let { connectionBucketLabel(it.bucket, uiLoc) }.orEmpty() },
        onSelect = { kind -> kind?.let(onPick) }
    )
    if (current != null && current.isLatencySensitiveIn(tempo)) {
        Text(GameplayLocalization.web("latencySensitiveTheHost", uiLoc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (current != null && current.needsInternet && !OfflineCopy.isOnline) {
        Text(GameplayLocalization.web("connectionNeedsInternet", uiLoc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

// ---- Join ----------------------------------------------------------------------------------

@Composable
fun JoinScreen(app: WebAppState, screen: WebScreen.Join, wide: Boolean) {
    val uiLoc = LocalAppLocale.current.code
    var name by remember { mutableStateOf(app.profile.displayName) }
    // Keyed by the invite, so scanning a new one while this screen is open fills in its code.
    var room by remember(screen.roomCode) { mutableStateOf(screen.roomCode.orEmpty()) }
    var offer by remember(screen.rtcOffer) { mutableStateOf(screen.rtcOffer.orEmpty()) }
    var turn by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var answerCode by remember { mutableStateOf<String?>(null) }
    // Each Accept starts a new attempt; a reply from an older invite is dropped, never shown.
    var answerAttempt by remember { mutableStateOf(0) }
    // A new invite (scanned or opened while Join is up) retires the old one's reply code.
    LaunchedEffect(screen.rtcOffer) {
        if (answerCode != null || answerAttempt > 0) {
            answerAttempt++
            answerCode = null
            status = null
        }
    }

    fun saveName() {
        app.profile = app.profile.copy(displayName = BotIdentityCatalog.sanitizeHumanName(name, "Player"))
        WebPrefs.saveProfile(app.profile)
    }

    WebShell(app, wide) {
        Page(GameplayLocalization.web("joinATable", uiLoc), onBack = null) {
            OutlinedTextField(value = name, onValueChange = { name = it.take(24) }, label = { Text(GameplayLocalization.party("yourName", uiLoc)) }, singleLine = true, modifier = Modifier.fillMaxWidth())

            if (!OfflineCopy.isOnline) {
                SelectableText {
                    Text(
                        GameplayLocalization.web("offlineJoining", uiLoc),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }
            status?.let {
                SelectableText {
                    Text(
                        GameplayLocalization.status(it, uiLoc),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }
            app.pendingSafetyCode?.let { SelectableText { Text(GameplayLocalization.web("safetyCodeCompareWithHostFormat", uiLoc, it)) } }
            SettingsGroup(GameplayLocalization.web("remoteRelayRoomCode", uiLoc)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = room, onValueChange = { room = InviteLinkCodec.roomCodeFromInput(it) }, label = { Text(GameplayLocalization.party("tableCode", uiLoc)) }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(onClick = {
                        saveName()
                        status = "Connecting to the relay…"
                        joinRelay(app, room) { status = it }
                    }, enabled = room.length >= 4, modifier = Modifier.heightIn(min = 48.dp)) { Text(GameplayLocalization.app("join", uiLoc)) }
                }
            }

            if (BluetoothLink.isAvailable()) {
                SettingsGroup(GameplayLocalization.web("sameRoomBluetooth", uiLoc)) {
                    SelectableText {
                        Text(GameplayLocalization.web("bluetoothJoinHelp", uiLoc), style = MaterialTheme.typography.bodyMedium)
                    }
                    Button(onClick = {
                        saveName()
                        status = "Choose the host's phone from the list…"
                        joinBluetooth(app) { status = it }
                    }, modifier = Modifier.heightIn(min = 48.dp)) { Text(GameplayLocalization.web("findTheHostsPhone", uiLoc)) }
                }
            }

            SettingsGroup(GameplayLocalization.web("remoteBrowserDirectInvite", uiLoc)) {
                OutlinedTextField(value = offer, onValueChange = {
                    val next = it.trim()
                    if (next != offer) { answerAttempt++; answerCode = null; status = null }
                    offer = next
                }, label = { Text(GameplayLocalization.web("inviteCodeOrOpen", uiLoc)) }, maxLines = 2, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    saveName()
                    status = "Preparing your reply code…"
                    answerCode = null
                    val attempt = ++answerAttempt
                    joinRtc(app, offer, onAnswer = {
                        if (attempt == answerAttempt) {
                            answerCode = it
                            status = if (it == null) "That invite didn't work." else "Send this reply code back to the host."
                        }
                    }, onStatus = { if (attempt == answerAttempt) status = it })
                }, enabled = offer.length > 20, modifier = Modifier.heightIn(min = 48.dp)) { Text(GameplayLocalization.web("acceptInvite", uiLoc)) }
                answerCode?.let { CodeBlock(GameplayLocalization.web("replyCodeForThe", uiLoc), it) }
            }

            SettingsGroup(GameplayLocalization.web("turnCodeMessengerQr", uiLoc)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = turn, onValueChange = { turn = it }, label = { Text(GameplayLocalization.web("pasteATurnCode", uiLoc)) }, maxLines = 2, modifier = Modifier.weight(1f))
                    Button(onClick = { saveName(); app.openTurnCode(turn) }, enabled = MessageTurnCodec.extractCode(turn) != null, modifier = Modifier.heightIn(min = 48.dp)) { Text(GameplayLocalization.web("open", uiLoc)) }
                }
                // A tag read or QR scan after leaving Join must not open anything.
                DisposableEffect(Unit) { onDispose { nfcCancel(); scanCancel() } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (scanAvailable()) OutlinedButton(onClick = { scanQr { text -> if (text.isNotBlank()) app.handleScanned(text) } }) { Text(GameplayLocalization.ui("scanQrButton", uiLoc)) }
                    if (nfcAvailable()) OutlinedButton(onClick = { status = "Hold the phone to the NFC tag…"; nfcRead { text -> if (text.isNotBlank()) app.handleScanned(text) else status = "No NFC tag read." } }) { Text(GameplayLocalization.web("tapNfc", uiLoc)) }
                }
                SoundListen { saveName(); app.openTurnCode(it) }
            }

            UseAsTvCard(app)

            SettingsGroup(GameplayLocalization.web("sameWiFi", uiLoc)) {
                SelectableText {
                    Text(
                        GameplayLocalization.web("withAnAndroidHost", uiLoc),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

/** A scanned QR or NFC payload can be any of our links or a bare code. */
fun WebAppState.handleScanned(text: String) {
    val room = InviteLinkCodec.roomCodeFromInvite(text)
    when {
        MessageTurnCodec.extractCode(text) != null -> openTurnCode(text)
        room != null -> open(WebScreen.Join(roomCode = room))
        text.contains("#party=") -> open(WebScreen.Party(text.substringAfter("#party=").take(8).uppercase()))
        text.contains("#rtc=") -> open(WebScreen.Join(rtcOffer = text.substringAfter("#rtc=")))
        text.startsWith(RtcLink.OFFER_PREFIX) -> open(WebScreen.Join(rtcOffer = text))
        text.length in 4..8 -> open(WebScreen.Join(roomCode = text.uppercase()))
        else -> notice = "That code isn't one this app understands."
    }
}

/** Wires a live link to a [GuestSession] once the Hub's first resync arrives. */
private class GuestWiring(val app: WebAppState, val onNoSeat: () -> Unit, val onStatus: (String) -> Unit) : LinkListener {
    var session: GuestSession? = null
    var hubPeer: String = ""

    /** True while [link] is still the join attempt on show; an abandoned attempt stays quiet. */
    fun isCurrent(link: PeerLink): Boolean = app.pendingGuestLink === link

    override fun onPeerConnected(link: PeerLink, peerId: String) {
        if (session == null && !isCurrent(link)) return link.close()
        hubPeer = peerId
        if (session == null) app.pendingSafetyCode = (link as? RelayLink)?.safetyCodeFor(peerId)
        onStatus("Connected. Waiting for the host to seat you…")
        link.send(peerId, TableMessage.PeerHello(roomCode = (link as? RelayLink)?.roomCode.orEmpty(), peerId = app.profile.publicKeyHex, displayName = app.profile.displayName, signsBallots = false, isBrowserGuest = true))
        // Mid-match this is the table's new Hub: ask it for this Seat's view.
        session?.followHub(peerId)
    }

    override fun onPeerDisconnected(link: PeerLink, peerId: String) {
        val s = session
        if (s != null) s.onDisconnected() else if (isCurrent(link)) {
            app.pendingSafetyCode = null
            onStatus("The host left.")
        }
    }

    override fun onMessage(link: PeerLink, peerId: String, message: TableMessage) {
        val existing = session
        if (existing != null) {
            existing.onMessage(message)
            return
        }
        // Only the latest join attempt may open a table; an abandoned one closes quietly.
        if (!isCurrent(link)) {
            link.close()
            return
        }
        when (message) {
            is TableMessage.SeatView -> {
                val s = runCatching { GuestSession(app.profile, link, peerId, message) }.getOrNull()
                    ?: return onStatus("The host is playing a game this version doesn't know.")
                session = s
                app.pendingGuestLink = null
                app.pendingSafetyCode = null
                app.open(WebScreen.Table(s))
            }
            is TableMessage.SeatBotTakeover -> if (message.seatIndex == -1) {
                // Leave the room, so a place stays free for the Player the Seat is waiting for.
                link.close()
                app.pendingSafetyCode = null
                onStatus(if (link is RelayLink) "The host has no free room-code Seat for you." else "The host has no free Bluetooth Seat for you.")
                onNoSeat()
            }
            // The code was a TV's party code, not a table's.
            is TableMessage.PartyState -> (link as? RelayLink)?.roomCode?.let { app.joinParty(it) }
            else -> Unit
        }
    }

    override fun onStatus(link: PeerLink, status: String) {
        if (session != null || isCurrent(link)) onStatus(status)
        // At the table the Join screen's line is out of sight.
        if (link is BluetoothLink) session?.showWhileAway(status)
    }
}

/**
 * Joins the table in [room]. A guest table whose own connection drops (the phone slept, or changed
 * network) comes back through here with itself as [rejoining], until it is back or the room is gone.
 */
internal fun joinRelay(
    app: WebAppState,
    room: String,
    attempt: Int = 0,
    rejoining: GuestSession? = null,
    onNoSeat: () -> Unit = {},
    onStatus: (String) -> Unit
) {
    val wiring = GuestWiring(app, onNoSeat, onStatus)
    val link = RelayLink(WebPrefs.relayUrl, app.profile, wiring)
    app.replacePendingGuestLink(link)
    link.join(
        room,
        onJoined = { if (wiring.isCurrent(link)) onStatus("In room $it. Securing the connection…") },
        onError = { err ->
            val dropped = wiring.session ?: rejoining
            if (dropped != null && !link.isOpen) {
                if (!dropped.released && !RelayLink.isRoomGone(err)) retryLater(REJOIN_RETRY_MS) {
                    if (app.isShowing(dropped)) joinRelay(app, room, rejoining = dropped, onNoSeat = onNoSeat, onStatus = onStatus)
                }
                return@join
            }
            if (!wiring.isCurrent(link)) return@join
            // A Player the Hub just let go may still be leaving the room: try again shortly, a few times,
            // unless a newer join attempt has replaced this one meanwhile.
            if (err.startsWith("room full") && attempt < ROOM_FULL_RETRIES) {
                onStatus("The room is full right now. Trying again…")
                retryLater(ROOM_FULL_RETRY_MS) { if (wiring.isCurrent(link)) joinRelay(app, room, attempt + 1, onNoSeat = onNoSeat, onStatus = onStatus) }
            } else onStatus(err)
        }
    )
}

private const val REJOIN_RETRY_MS = 3000
private const val ROOM_FULL_RETRIES = 5
private const val ROOM_FULL_RETRY_MS = 2000

@JsFun("(ms, cb) => { setTimeout(() => cb(), ms); }")
internal external fun retryLater(ms: Int, cb: () -> Unit)

private fun joinRtc(app: WebAppState, offer: String, onAnswer: (String?) -> Unit, onStatus: (String) -> Unit) {
    val wiring = GuestWiring(app, onNoSeat = {}, onStatus)
    val link = RtcLink.acceptOffer(offer, wiring) { answeredLink, answer ->
        // An answer for an attempt the player has left behind is dropped with it.
        if (wiring.isCurrent(answeredLink)) onAnswer(answer)
    }
    app.replacePendingGuestLink(link)
}

/** Joins an Android host's Bluetooth table. Call it straight from a click: browsers show their device list only then. */
private fun joinBluetooth(app: WebAppState, onStatus: (String) -> Unit) {
    val wiring = GuestWiring(app, onNoSeat = {}, onStatus)
    val link = BluetoothLink(app.profile, wiring)
    app.replacePendingGuestLink(link)
    link.pickHostAndJoin()
}

@Composable
fun CodeBlock(title: String, code: String, link: String? = null) {
    val uiLoc = LocalAppLocale.current.code
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            SelectableText {
                Text(title, fontWeight = FontWeight.Bold)
            }
            val payload = link ?: code
            if (payload.length <= 4000) QrCodeView(payload = payload, caption = GameplayLocalization.web("scanWithTheOther", uiLoc))
            var showFull by remember(payload) { mutableStateOf(false) }
            var copyNote by remember(payload) { mutableStateOf<String?>(null) }
            SelectableText {
                Text(if (!showFull && payload.length > 160) payload.take(150) + "…" else payload, style = MaterialTheme.typography.bodySmall)
            }
            if (payload.length > 160) {
                TextButton(onClick = { showFull = !showFull }) { Text(if (showFull) GameplayLocalization.web("showLess", uiLoc) else GameplayLocalization.web("showTheFullCode", uiLoc)) }
            }
            val copied: (Boolean) -> Unit = { ok ->
                copyNote = if (ok) GameplayLocalization.web("copied", uiLoc) else GameplayLocalization.web("couldntCopyShowThe", uiLoc)
                if (!ok) showFull = true
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { Browser.copyToClipboard(payload, copied) }) { Text(GameplayLocalization.web("copy", uiLoc)) }
                OutlinedButton(onClick = { Browser.shareOrCopy(title, payload) { result ->
                    when (result) {
                        Browser.ShareResult.COPIED -> copied(true)
                        Browser.ShareResult.FAILED -> copied(false)
                        Browser.ShareResult.SHARED, Browser.ShareResult.CANCELLED -> Unit
                    }
                } }) { Text(GameplayLocalization.ui("share", uiLoc)) }
                if (nfcAvailable() && link != null) OutlinedButton(onClick = { nfcWrite(link) {} }) { Text(GameplayLocalization.web("writeNfcTag", uiLoc)) }
            }
            copyNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            if (MessageTurnCodec.extractCode(code) != null) SoundSend(code)
        }
    }
}

// ---- Table ---------------------------------------------------------------------------------

@Composable
fun TableScreen(app: WebAppState, session: TableSession, localeCode: String) {
    session.localeTag = localeCode
    @Suppress("UNUSED_EXPRESSION") session.tick
    val snap = session.snapshot()
    val hub = session as? HubSession
    val turnGuest = session as? TurnGuestSession
    var aiPace by remember { mutableStateOf(WebPrefs.aiPaceMs) }
    // Keyed by the session: opening another table (a turn link, say) drops the old table's dialogs.
    var showImport by remember(session) { mutableStateOf(false) }
    var sendCode by remember(session) { mutableStateOf<String?>(null) }
    var pickingNextGame by remember(session) { mutableStateOf(false) }
    val guestSafetyCode = (session as? GuestSession)?.safetyCode
    var showSafetyCode by remember(session) { mutableStateOf(false) }

    var nowMs by remember { mutableStateOf(Browser.nowMs()) }
    val timer = snap.ruleset.turnTimer
    if (timer.enabled) {
        LaunchedEffect(session) {
            while (true) {
                delay(500)
                nowMs = Browser.nowMs()
            }
        }
    }
    val secondsLeft = session.turnCountdown(nowMs)

    if (hub != null) {
        LaunchedEffect(hub) {
            while (true) {
                delay(1000)
                hub.onTick()
            }
        }
        LaunchedEffect(hub, session.tick) {
            if (hub.shouldStepAi()) {
                delay(aiPace)
                hub.stepAi()
            }
        }
    }

    val seatSnapshots = if (snap.playMode == PlayMode.SPLIT_TABLE && hub != null) {
        hub.localSeats().sorted().map { session.controller.snapshot(it, localeCode) }.takeIf { it.size in 2..4 } ?: emptyList()
    } else emptyList()

    val showsHint = hub != null && (hub.coaches || hub.hintAsked && !snap.dealComplete)
    // Working out a move takes a moment in some games, so only when the table or the language changes.
    val coachHint = remember(session, session.tick, localeCode, showsHint, snap.viewingSeatIndex, snap.awaitingPrivacyHandoffForSeat) {
        if (showsHint) session.controller.coachHint(snap.viewingSeatIndex, localeCode) else null
    }

    Column(Modifier.fillMaxSize()) {
        session.banner?.let { b ->
            Text(
                GameplayLocalization.status(b, localeCode),
                modifier = Modifier.fillMaxWidth().padding(8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.tertiary,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        TurnAlertOffer(session, localeCode)
        if (hub != null && hub.isTableOnly && snap.dealComplete && snap.matchWinnerHeadline == null) {
            // No Seat plays on this screen, so the Hub starts the next Deal itself.
            Button(onClick = { session.validationMessage = hub.startNextDealAsHub() }, modifier = Modifier.padding(8.dp)) {
                Text(GameplayLocalization.web("startTheNextDeal", localeCode))
            }
        }
        if (turnGuest != null && turnGuest.turnFinished) {
            val heading = when (turnGuest.replyStatus) {
                TableMatchController.MirrorReplyStatus.AWAITS_FOLLOW_UP ->
                    GameplayLocalization.web("sendThisReplyToFormat", localeCode, turnGuest.packet.senderName)
                TableMatchController.MirrorReplyStatus.UNKNOWN ->
                    GameplayLocalization.web("replyReadySendThisFormat", localeCode, turnGuest.packet.senderName)
                TableMatchController.MirrorReplyStatus.TURN_DONE ->
                    GameplayLocalization.web("yourTurnIsDoneFormat", localeCode, turnGuest.packet.senderName)
            }
            CodeBlock(heading, remember(session.tick) { turnGuest.replyCode() })
        }
        Box(Modifier.weight(1f)) {
            AdaptiveTableScreen(
                snapshot = snap,
                selectedCardIds = session.selectedCardIds,
                skin = app.skin,
                learnerOverlay = hub?.learnerOverlay ?: com.cardgames.core.model.LearnerOverlayConfig(),
                hapticsEnabled = false,
                soundEnabled = WebPrefs.soundEnabled,
                callouts = session.callouts,
                coachHintBanner = coachHint,
                // Over the table, so the game goes on and closing it comes back here.
                onOpenTutorial = { app.help = WebHelp.Tutorial(snap.preset, snap.ruleset) },
                onOpenSwitchGame = hub?.let { { pickingNextGame = true } },
                validationMessage = session.validationMessage,
                seatSnapshots = seatSnapshots,
                onToggleCardSelection = { session.toggleCard(it) },
                onPlaySelected = { session.playSelected() },
                onTriggerAction = { session.triggerAction(snap.viewingSeatIndex, it) },
                onTriggerSeatAction = { seat, act -> session.triggerAction(seat, act) },
                onPlaySeatCards = { seat, cards -> session.playSeatCards(seat, cards) },
                onConfirmPrivacyHandoff = { session.confirmHandoff() },
                onCycleSkin = {
                    val all = com.cardgames.core.model.RegionalSuitSkin.entries
                    app.skin = all[(all.indexOf(app.skin) + 1) % all.size]
                },
                aiPaceMs = aiPace,
                onSelectAiPaceMs = { aiPace = it; WebPrefs.aiPaceMs = it },
                onUndoLastMove = hub?.takeIf { it.canTakeMovesBack }?.let { h -> { h.undoLastMove() } },
                // A practice game shows its coach's hints all the time.
                onRequestSoloHint = hub?.takeIf { !it.coaches }?.let { h -> { h.hintAsked = true } },
                onDismissSoloHint = { hub?.hintAsked = false },
                onEmitCallout = if (session.canCallOut) session::callOut else null,
                onDismissValidation = { session.validationMessage = null },
                onExplainIllegalCard = { session.validationMessage = it },
                onPauseAndExit = { app.askToLeaveTable(if (app.party != null) ({ app.open(WebScreen.Party()) }) else null) },
                leavingEndsGame = hub?.isSaved != true,
                turnSecondsRemaining = secondsLeft,
                turnTimerTotalSeconds = if (timer.enabled) timer.secondsPerTurn else null,
                onToggleAfkBot = null,
                isNetworked = session.isNetworked,
                onOpenSyncMethods = when {
                    hub != null -> ({ hub.showConnections = true })
                    guestSafetyCode != null -> ({ showSafetyCode = true })
                    else -> null
                },
                onSendTurn = hub?.takeIf { it.turnCodeSeatOnTurn() != null }?.let { h -> { sendCode = h.buildTurnCode() } },
                onImportTurn = hub?.takeIf { it.turnCodeSeatOnTurn() != null }?.let { { showImport = true } },
                pendingTurnSyncPrompt = hub?.turnCodeSeatOnTurn() != null,
                activeSyncMode = if (hub?.turnCodeSeatOnTurn() != null) PlayMode.SMS_MMS_RCS else null
            )
        }
    }

    if (hub != null && pickingNextGame) {
        QuickStartGamePickerSheet(
            targetMode = snap.playMode,
            title = GameplayLocalization.tableUi("switchGameKeepRoom", localeCode),
            registry = app.registry,
            favoritePresetIds = app.favorites,
            recentPresetIds = app.recents,
            customGameNames = emptyMap(),
            preferredSkin = app.skin,
            onSelectPreset = { p, r, _ -> app.openNextGame(hub, p, r) },
            // Every game can be found with the search here; leaving for Browse would close the table.
            onBrowseAll = null,
            onDismiss = { pickingNextGame = false }
        )
    }
    if (hub != null && hub.showConnections) ConnectionsDialog(hub) { hub.showConnections = false }
    if (showSafetyCode && guestSafetyCode != null) {
        AlertDialog(
            onDismissRequest = { showSafetyCode = false },
            confirmButton = { TextButton(onClick = { showSafetyCode = false }) { Text(GameplayLocalization.ui("close", localeCode)) } },
            title = { Text(GameplayLocalization.web("connections", localeCode)) },
            text = { SelectableText { Text(GameplayLocalization.web("safetyCodeCompareWithHostFormat", localeCode, guestSafetyCode)) } }
        )
    }
    hub?.handoffNotice?.let { msg ->
        AlertDialog(onDismissRequest = { hub.handoffNotice = null }, confirmButton = { TextButton(onClick = { hub.handoffNotice = null }) { Text("OK") } }, text = { SelectableText { Text(GameplayLocalization.status(msg, localeCode)) } })
    }
    sendCode?.let { code ->
        AlertDialog(
            onDismissRequest = { sendCode = null },
            confirmButton = { TextButton(onClick = { sendCode = null }) { Text(GameplayLocalization.app("done", localeCode)) } },
            title = { Text(GameplayLocalization.web("sendThisTurn", localeCode)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { CodeBlock(GameplayLocalization.web("turnForThePlayer", localeCode), code, link = hub?.turnLink(code)) } }
        )
    }
    if (showImport && hub != null) {
        var text by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text(GameplayLocalization.web("importTheirReply", localeCode)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(GameplayLocalization.web("replyCode", localeCode)) }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                    DisposableEffect(Unit) { onDispose { nfcCancel(); scanCancel() } }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (scanAvailable()) OutlinedButton(onClick = { scanQr { if (it.isNotBlank()) text = it } }) { Text(GameplayLocalization.ui("scanQrButton", localeCode)) }
                        if (nfcAvailable()) OutlinedButton(onClick = { nfcRead { if (it.isNotBlank()) text = it } }) { Text(GameplayLocalization.web("tapNfc", localeCode)) }
                    }
                    SoundListen { heard ->
                        error = hub.importTurnCode(heard)
                        if (error == null) showImport = false
                    }
                    error?.let { Text(GameplayLocalization.status(it, localeCode), color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    error = hub.importTurnCode(text)
                    if (error == null) showImport = false
                }) { Text(GameplayLocalization.app("import", localeCode)) }
            },
            dismissButton = { TextButton(onClick = { showImport = false }) { Text(GameplayLocalization.ui("cancel", localeCode)) } }
        )
    }
}

@Composable
fun ConnectionsDialog(hub: HubSession, onDismiss: () -> Unit) {
    val uiLoc = LocalAppLocale.current.code
    @Suppress("UNUSED_EXPRESSION") hub.tick
    val options = remember(hub.tempo) { hubConnectionsFor(hub.tempo) }
    var refusal by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(GameplayLocalization.ui("close", uiLoc)) } },
        title = { Text(GameplayLocalization.web("connections", uiLoc)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val statuses = hub.statuses()
                if (statuses.any { it.kind == ConnectionKind.RELAY_ROOM_CODE }) {
                    LaunchedEffect(Unit) { hub.ensureRelayRoom() }
                    DisposableEffect(Unit) { onDispose { hub.roomNotice = null } }
                    hub.roomNotice?.let { SelectableText { Text(GameplayLocalization.status(it, uiLoc), color = MaterialTheme.colorScheme.primary) } }
                    val code = hub.relayRoomCode
                    when {
                        code != null -> CodeBlock(GameplayLocalization.web("roomCodeFormat", uiLoc, code), code, link = "${Browser.siteBase()}#join=$code")
                        hub.relayError != null -> {
                            SelectableText {
                                Text(GameplayLocalization.web("relayFormat", uiLoc, GameplayLocalization.status(hub.relayError.orEmpty(), uiLoc)), color = MaterialTheme.colorScheme.error)
                            }
                            OutlinedButton(onClick = { hub.ensureRelayRoom() }) { Text(GameplayLocalization.app("tryAgain", uiLoc)) }
                        }
                        else -> Text(GameplayLocalization.web("openingARelayRoom", uiLoc))
                    }
                }
                statuses.forEach { st ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SelectableText {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(GameplayLocalization.web("seatFormat", uiLoc, st.seatIndex + 1, st.name), fontWeight = FontWeight.Bold)
                                    Text("${connectionBucketLabel(st.kind.bucket, uiLoc)} · ${connectionLabel(st.kind, uiLoc)} · ${GameplayLocalization.status(st.state, uiLoc)}", style = MaterialTheme.typography.bodySmall)
                                    st.pending?.let { Text(GameplayLocalization.web("switchingToAtThisFormat", uiLoc, connectionLabel(it, uiLoc)), style = MaterialTheme.typography.bodySmall) }
                                    hub.relaySafetyCode(st.seatIndex)?.let { Text(GameplayLocalization.web("safetyCodeCompareItFormat", uiLoc, it, st.name), style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                            if (st.kind == ConnectionKind.BROWSER_DIRECT_INVITE && st.state != "Connected") {
                                val offer = hub.rtcOffers[st.seatIndex]
                                if (offer == null) {
                                    OutlinedButton(onClick = { hub.createRtcInvite(st.seatIndex) }) { Text(GameplayLocalization.web("createInvite", uiLoc)) }
                                } else {
                                    CodeBlock(GameplayLocalization.web("inviteForFormat", uiLoc, st.name), offer, link = "${Browser.siteBase()}#rtc=$offer")
                                    var answer by remember(st.seatIndex) { mutableStateOf("") }
                                    var result by remember(st.seatIndex) { mutableStateOf<String?>(null) }
                                    OutlinedTextField(value = answer, onValueChange = { answer = it.trim() }, label = { Text(GameplayLocalization.web("theirReplyCode", uiLoc)) }, maxLines = 2, modifier = Modifier.fillMaxWidth())
                                    Button(onClick = { hub.completeRtcInvite(st.seatIndex, answer) { ok -> result = if (ok) "Connecting…" else "That reply didn't match this invite." } }) { Text(GameplayLocalization.app("connect", uiLoc)) }
                                    result?.let { Text(GameplayLocalization.status(it, uiLoc)) }
                                }
                            }
                            if (!st.kind.isLocal) {
                                val held = st.state == "AI is holding this Seat"
                                OutlinedButton(onClick = { hub.letAiHold(st.seatIndex, !held) }) { Text(if (held) GameplayLocalization.web("giveTheSeatBack", uiLoc) else GameplayLocalization.app("letAnAiHoldThe", uiLoc)) }
                                if (hub.hasPlayer(st.seatIndex)) {
                                    OutlinedButton(onClick = { hub.releaseSeat(st.seatIndex) }) { Text(GameplayLocalization.app("letSomeoneElseTakeThis", uiLoc)) }
                                }
                            }
                            ConnectionPicker(st.pending ?: st.kind, options, hub.tempo) { to -> refusal = hub.requestSwitch(st.seatIndex, to) }
                        }
                    }
                }
                refusal?.let { SelectableText { Text(GameplayLocalization.status(it, uiLoc), color = MaterialTheme.colorScheme.error) } }
                hub.joinNotice?.let { SelectableText { Text(GameplayLocalization.status(it, uiLoc), color = MaterialTheme.colorScheme.error) } }
                hub.turnReplyNotice?.let { SelectableText { Text(GameplayLocalization.status(it, uiLoc), color = MaterialTheme.colorScheme.error) } }
                val log = hub.switcher.log
                if (log.isNotEmpty()) {
                    SelectableText {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(GameplayLocalization.web("connectionLog", uiLoc), fontWeight = FontWeight.Bold)
                            log.takeLast(12).forEach { e ->
                                val who = if (e.seatIndex >= 0) GameplayLocalization.app("seatFormat", uiLoc, e.seatIndex + 1) else GameplayLocalization.web("wholeTable", uiLoc)
                                Text("$who: ${GameplayLocalization.status(e.note, uiLoc)}" + (e.to?.let { " (${connectionLabel(it, uiLoc)})" } ?: ""), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    )
}

// ---- Settings, about & licenses -------------------------------------------------------------

@Composable
fun SettingsScreen(app: WebAppState, wide: Boolean) {
    var licenseText by remember { mutableStateOf<Pair<String, String>?>(null) }
    var relayUrl by remember { mutableStateOf(WebPrefs.relayUrl) }
    var relaySaved by remember { mutableStateOf(false) }
    var relaySaveFailed by remember { mutableStateOf(false) }
    var sound by remember { mutableStateOf(WebPrefs.soundEnabled) }
    var aiPace by remember { mutableStateOf(WebPrefs.aiPaceMs) }
    val locale = LocalAppLocale.current
    val strings = LocalAppStrings.current
    val lang = locale.code
    val display = app.display
    val browserWantsContrast = remember { Browser.prefersMoreContrast() }
    LaunchedEffect(licenseText?.first) {
        val (name, _) = licenseText ?: return@LaunchedEffect
        val text = Browser.fetchText("licenses/$name") ?: GameplayLocalization.web("couldntLoadFormat", lang, name)
        licenseText = name to text
    }
    WebShell(app, wide) {
        Page(GameplayLocalization.web("settings", lang), onBack = null) {
            LanguageSettings(
                languageTag = app.languageTag,
                detectedSystemLocale = CatalogLocalizationRegistry.resolveEffectiveLocale(
                    CatalogLocalizationRegistry.SYSTEM_LOCALE_TAG, Browser.language()
                ),
                onSelect = { app.languageTag = it }
            )

            SettingsGroup(strings.accessibilityAndDisplay, icon = AppIcons.AccessibilityNew) {
                val highContrast = display.highContrast ?: browserWantsContrast
                val reduceMotion = display.reduceMotion || Browser.prefersReducedMotion()
                AccessibleSwitchRow(
                    title = GameplayLocalization.settings("maxAccessibility", lang),
                    subtitle = GameplayLocalization.settings("maxAccessibilitySub", lang),
                    checked = highContrast && reduceMotion && display.showDescriptions,
                    onCheckedChange = { app.updateDisplay(display.withMaxAccessibility(it)) }
                )
                HorizontalDivider()
                AccessibleSwitchRow(
                    title = GameplayLocalization.settings("showDescriptions", lang),
                    subtitle = GameplayLocalization.settings("showDescriptionsSub", lang),
                    checked = display.showDescriptions,
                    onCheckedChange = { app.updateDisplay(display.copy(showDescriptions = it)) }
                )
                AccessibleSwitchRow(
                    title = strings.highContrastMode,
                    subtitle = GameplayLocalization.settings("highContrastSub", lang),
                    status = if (display.highContrast == null) GameplayLocalization.web("followingYourBrowsersContrast", lang) else null,
                    checked = highContrast,
                    onCheckedChange = { app.updateDisplay(display.copy(highContrast = it)) }
                )
                AccessibleSwitchRow(
                    title = strings.reduceMotion,
                    subtitle = GameplayLocalization.settings("reduceMotionSub", lang),
                    status = if (Browser.prefersReducedMotion()) GameplayLocalization.web("yourBrowserAlreadyAsks", lang) else null,
                    checked = reduceMotion,
                    onCheckedChange = { app.updateDisplay(display.copy(reduceMotion = it)) }
                )
                ChoiceField(
                    label = GameplayLocalization.web("textSize", lang),
                    options = WebDisplayPrefs.TEXT_SCALES,
                    selected = display.textScale,
                    optionLabel = { "${(it * 100).roundToInt()}%" },
                    onSelect = { app.updateDisplay(display.copy(textScale = it)) }
                )
            }

            SettingsGroup(GameplayLocalization.settings("appearanceGroup", lang), icon = AppIcons.Palette) {
                AppearanceSettings(
                    themeMode = display.themeMode,
                    skin = display.skin,
                    felt = display.felt,
                    cardBack = display.cardBack,
                    onThemeMode = { app.updateDisplay(display.copy(themeMode = it)) },
                    onSkin = { app.updateDisplay(display.copy(skin = it)) },
                    onFelt = { app.updateDisplay(display.copy(felt = it)) },
                    onCardBack = { app.updateDisplay(display.copy(cardBack = it)) }
                )
            }

            SettingsGroup(GameplayLocalization.settings("atTheTable", lang), icon = AppIcons.GridView) {
                AiPaceField(paceMs = aiPace, onSelect = { aiPace = it; WebPrefs.aiPaceMs = it })
                AccessibleSwitchRow(
                    title = strings.tableSoundEffects,
                    subtitle = GameplayLocalization.settings("soundSub", lang),
                    checked = sound,
                    onCheckedChange = { sound = it; WebPrefs.soundEnabled = it }
                )
                TurnAlertSetting(lang)
            }

            OfflineSettings()

            ExpandableSettingsGroup(GameplayLocalization.ui("connectionLabel", lang), icon = AppIcons.Wifi) {
                OutlinedTextField(
                    value = relayUrl,
                    onValueChange = { relayUrl = it; relaySaved = false; relaySaveFailed = false },
                    label = { Text(GameplayLocalization.web("relayAddressWss", lang)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = {
                        // Keep what the player typed if the browser won't store it.
                        relaySaveFailed = !WebPrefs.saveRelayUrl(relayUrl)
                        relaySaved = !relaySaveFailed
                        if (relaySaved) relayUrl = WebPrefs.relayUrl
                    }) { Text(GameplayLocalization.web("saveRelayAddress", lang)) }
                    if (relaySaveFailed) {
                        SelectableText {
                            Text(
                                GameplayLocalization.web("thisBrowserDidntSave", lang),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            )
                        }
                    }
                    if (relaySaved) {
                        Text(GameplayLocalization.web("saved", lang), color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                }
                SelectableText {
                    Text(GameplayLocalization.web("yourPlayerIdFormat", lang, app.profile.publicKeyHex.take(16)), style = MaterialTheme.typography.bodySmall)
                }
            }

            var stats by remember { mutableStateOf(PlayRecords.stats()) }
            var replays by remember { mutableStateOf(PlayRecords.replays()) }
            PlayRecordCard(
                stats = stats,
                dealHistory = replays,
                skin = display.skin,
                registry = app.registry,
                notice = if (PlayRecords.isStored) null else GameplayLocalization.settings("recordsNotStored", lang),
                onClear = {
                    PlayRecords.clear()
                    stats = PlayRecords.stats()
                    replays = PlayRecords.replays()
                }
            )

            ExpandableSettingsGroup(GameplayLocalization.web("aboutLicenses", lang), icon = AppIcons.MenuBook) {
                SelectableText {
                    Text(
                        GameplayLocalization.web("multiplayerCardGamesFor", lang),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                SelectableText {
                    Text(
                        "Game code: MIT License, Multiplayer Card Games Contributors.\n" +
                            "Fraunces and Plus Jakarta Sans fonts: SIL Open Font License 1.1 (see their authors in NOTICE).\n" +
                            "Kotlin, kotlinx.coroutines, Compose Multiplatform, Skiko and Jetpack Compose: Apache License 2.0, " +
                            "JetBrains s.r.o., the Android Open Source Project and their contributors.\n" +
                            "Skia (inside Skiko): BSD 3-Clause, Google LLC.\n" +
                            "WebRTC direct invites use Google's public STUN server only to discover your public address; no game data passes through it.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("WEB-NOTICES.txt", "LICENSE.txt", "NOTICE.txt", "THIRD_PARTY_LICENSES.md", "OFL-1.1.txt", "APACHE-2.0.txt", "BSD-3-Clause.txt").forEach { name ->
                        AssistChip(
                            onClick = { licenseText = name to GameplayLocalization.web("loading", lang) },
                            label = { Text(name) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                    }
                }
                TextButton(onClick = { Browser.openUrl("${Browser.siteBase()}download/") }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(GameplayLocalization.web("downloadForWindowsMac", lang))
                    Spacer(Modifier.width(6.dp))
                    Icon(AppIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp).spokenAsText(GameplayLocalization.web("opensInANew", lang)))
                }
                TextButton(onClick = { Browser.openUrl(ProjectLinks.REPOSITORY) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(GameplayLocalization.app("sourceCode", lang))
                    Spacer(Modifier.width(6.dp))
                    Icon(AppIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp).spokenAsText(GameplayLocalization.web("opensInANew", lang)))
                }
                TextButton(onClick = { Browser.openUrl(ProjectLinks.REPORT_PROBLEM) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(GameplayLocalization.app("reportProblem", lang))
                    Spacer(Modifier.width(6.dp))
                    Icon(AppIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp).spokenAsText(GameplayLocalization.web("opensInANew", lang)))
                }
                TextButton(onClick = { Browser.openUrl("${Browser.siteBase()}privacy-policy.html") }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(GameplayLocalization.app("privacyPolicy", lang))
                    Spacer(Modifier.width(6.dp))
                    Icon(AppIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp).spokenAsText(GameplayLocalization.web("opensInANew", lang)))
                }
            }
        }
    }
    licenseText?.let { (name, text) ->
        AlertDialog(
            onDismissRequest = { licenseText = null },
            confirmButton = { TextButton(onClick = { licenseText = null }) { Text(GameplayLocalization.ui("close", lang)) } },
            title = { Text(name) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { SelectableText { Text(text, style = MaterialTheme.typography.bodySmall) } } }
        )
    }
}

// ---- Browser capabilities --------------------------------------------------------------------

@JsFun("() => !!(window.mcgScan && window.mcgScan.available())")
external fun scanAvailable(): Boolean

@JsFun("(cb) => window.mcgScan.scan((t) => cb(t))")
external fun scanQr(cb: (String) -> Unit)

/** Closes a QR scan in progress (overlay and camera) without reporting a result. */
@JsFun("() => { if (window.mcgScan && window.mcgScan.cancel) window.mcgScan.cancel(); }")
external fun scanCancel()

@JsFun("() => !!(window.mcgNfc && window.mcgNfc.available())")
external fun nfcAvailable(): Boolean

@JsFun("(text, cb) => window.mcgNfc.write(text, (ok) => cb(ok))")
external fun nfcWrite(text: String, cb: (Boolean) -> Unit)

@JsFun("(cb) => window.mcgNfc.read((t) => cb(t))")
external fun nfcRead(cb: (String) -> Unit)

@JsFun("() => { if (window.mcgNfc) window.mcgNfc.cancel(); }")
external fun nfcCancel()
