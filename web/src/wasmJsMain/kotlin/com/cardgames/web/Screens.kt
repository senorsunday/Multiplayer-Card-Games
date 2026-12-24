package com.cardgames.web

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.cardgames.app.data.AppThemeMode
import com.cardgames.app.data.CardBackPattern
import com.cardgames.app.data.TableFeltTheme
import com.cardgames.app.ui.AccessibleSwitchRow
import com.cardgames.app.ui.AppIcons
import com.cardgames.app.ui.LocalAppLocale
import com.cardgames.app.ui.LocalAppStrings
import com.cardgames.app.ui.SectionHeading
import com.cardgames.app.ui.widthForTextScale
import com.cardgames.core.catalog.GameplayLocalization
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.cardgames.core.model.BotIdentityCatalog
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.ClientPlatform
import com.cardgames.core.multiplayer.ConnectionBucket
import com.cardgames.core.multiplayer.ConnectionCadence
import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.multiplayer.SeatConnectionPolicy
import com.cardgames.core.protocol.TableMessage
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

private data class ShellTab(val label: String, val icon: ImageVector, val target: WebScreen, val isSelected: (WebScreen) -> Boolean)

private val shellTabs = listOf(
    ShellTab("Play", Icons.Filled.Home, WebScreen.Home) { it == WebScreen.Home },
    ShellTab("Browse", Icons.Filled.Search, WebScreen.Browse) { it == WebScreen.Browse },
    ShellTab("Join", AppIcons.Link, WebScreen.Join()) { it is WebScreen.Join },
    ShellTab("Settings", Icons.Filled.Settings, WebScreen.About) { it == WebScreen.About }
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
                        label = { Text(tab.label) },
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
            }
            VerticalDivider()
            Box(Modifier.weight(1f).fillMaxHeight()) { content() }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { content() }
            NavigationBar {
                shellTabs.forEach { tab ->
                    NavigationBarItem(
                        selected = tab.isSelected(app.screen),
                        onClick = { app.open(tab.target) },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    }
}

/** A readable column with a heading that screen readers can jump to, and a labelled Back button. */
@Composable
private fun Page(title: String, onBack: (() -> Unit)?, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onBack != null) {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() }
                )
            }
            content()
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** A titled group inside a [Page], announced as a heading. */
@Composable
private fun PageSection(title: String, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeading(title)
            content()
        }
    }
}

// ---- Lobby: per-Seat connections ------------------------------------------------------------

private class LobbySeat(name: String, isAi: Boolean, kind: ConnectionKind?) {
    var name by mutableStateOf(name)
    var isAi by mutableStateOf(isAi)
    var kind by mutableStateOf(kind)
    /** The party member this Seat is kept for, in TV party mode. */
    var playerId: String? = null
}

@Composable
fun LobbyScreen(app: WebAppState, screen: WebScreen.Lobby, localeCode: String) {
    val preset = screen.preset
    var ruleset by remember(screen) { mutableStateOf(screen.ruleset) }
    val tempo = preset.playTempo
    val options = remember(tempo) { hubConnectionsFor(tempo) }
    var seatCount by remember { mutableStateOf(preset.recommendedPlayers.minOrNull()?.coerceIn(preset.minPlayers, preset.maxPlayers) ?: preset.minPlayers) }
    var myName by remember { mutableStateOf(app.profile.displayName) }
    val seats = remember { mutableStateListOf<LobbySeat>() }
    while (seats.size < seatCount) {
        val i = seats.size
        seats += if (i == 0) LobbySeat(myName, false, ConnectionKind.PASS_AND_PLAY) else LobbySeat(BotIdentityCatalog.nextRandomBotName(seats.map { it.name }.toSet()), true, null)
    }
    while (seats.size > seatCount) seats.removeAt(seats.lastIndex)

    // Hosting a TV party: everyone in it gets a Seat, and people who join meanwhile are added.
    val guests = app.party?.takeIf { it.isHost }?.guests
    LaunchedEffect(guests) {
        if (guests == null) return@LaunchedEffect
        val seated = guests.take(preset.maxPlayers - 1)
        if (seatCount <= seated.size) seatCount = seated.size + 1
        while (seats.size < seatCount) seats += LobbySeat("", true, null)
        for (i in 1 until seats.size) {
            val seat = seats[i]
            val guest = seated.getOrNull(i - 1)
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
    val simplifiedNotice = remember(preset.id, localeCode) {
        com.cardgames.core.catalog.RulesFidelityCatalog.notice(preset.id, localeCode) { targetId ->
            com.cardgames.core.catalog.CatalogLocalizationRegistry.resolvePreset(targetId, localeCode)?.displayName ?: targetId
        }
    }

    Page(preset.displayName, onBack = { app.goBack() }) {
        Text(preset.summary, style = MaterialTheme.typography.bodyMedium)
        guests?.drop(minOf(seatCount, preset.maxPlayers) - 1)?.takeIf { it.isNotEmpty() }?.let { left ->
            Text(
                com.cardgames.core.catalog.GameplayLocalization.party("sittingOutFormat", localeCode, left.joinToString { it.name }),
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (simplifiedNotice != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(com.cardgames.core.catalog.GameplayLocalization.text("ruleAdvice", "simplifiedBadge", localeCode), fontWeight = FontWeight.SemiBold)
                    Text(simplifiedNotice, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        OutlinedTextField(
            value = myName,
            onValueChange = { myName = it.take(24); seats.firstOrNull()?.name = myName },
            label = { Text("Your name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Players: $seatCount",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }
            )
            OutlinedButton(
                onClick = { seatCount-- },
                enabled = seatCount > preset.minPlayers,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "Fewer players" }
            ) { Text("−", style = MaterialTheme.typography.titleLarge) }
            OutlinedButton(
                onClick = { seatCount++ },
                enabled = seatCount < preset.maxPlayers,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "More players" }
            ) { Text("+", style = MaterialTheme.typography.titleLarge) }
        }
        Text(
            "Pick how each human Player connects. Local means this device; Same-room and Remote Players join from their own device. " +
                "You can change a Seat's connection mid-Match; it takes effect at that Seat's next Safe Point.",
            style = MaterialTheme.typography.bodySmall
        )
        seats.forEachIndexed { index, seat ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccessibleSwitchRow(
                        title = "Seat ${index + 1}",
                        subtitle = if (seat.isAi) "AI Player. Switch on for a human Player." else "Human Player. Switch off for an AI Player.",
                        checked = !seat.isAi,
                        onCheckedChange = { human ->
                            seat.isAi = !human
                            seat.kind = if (human) (seat.kind ?: ConnectionKind.PASS_AND_PLAY) else null
                            if (human && BotIdentityCatalog.isBotDisplayName(seat.name)) seat.name = "Player ${index + 1}"
                            if (!human) seat.name = BotIdentityCatalog.nextRandomBotName(seats.map { it.name }.toSet())
                        }
                    )
                    if (!seat.isAi) {
                        OutlinedTextField(
                            value = seat.name,
                            onValueChange = { seat.name = it.take(24) },
                            label = { Text("Name (guests can rename themselves)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        ConnectionPicker(seat.kind, options, tempo) { seat.kind = it }
                    } else {
                        Text(seat.name, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        com.cardgames.app.ui.GameBalanceCard(preset = preset, ruleset = ruleset, onRulesetChange = { ruleset = it })
        RulesSection(preset, ruleset, localeCode) { ruleset = it }
        val blockedRules = ruleAdvice.filter { it.blocking }
        val ruleWarnings = ruleAdvice.filterNot { it.blocking }
        if (blockedRules.isNotEmpty() || ruleWarnings.isNotEmpty()) {
            Column(
                Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (blockedRules.isNotEmpty()) {
                    Text(com.cardgames.core.catalog.GameplayLocalization.text("ruleAdvice", "blockedHeading", localeCode), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                    blockedRules.forEach { Text("• ${it.message}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
                if (ruleWarnings.isNotEmpty()) {
                    Text(com.cardgames.core.catalog.GameplayLocalization.text("ruleAdvice", "warningsHeading", localeCode), fontWeight = FontWeight.SemiBold)
                    ruleWarnings.forEach { Text("• ${it.message}", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        if (problems.isNotEmpty()) {
            Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                problems.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        Button(
            onClick = {
                app.profile = app.profile.copy(displayName = BotIdentityCatalog.sanitizeHumanName(myName, "Player"))
                WebPrefs.saveProfile(app.profile)
                startHub(app, screen.copy(ruleset = ruleset), seats.mapIndexed { i, s -> Triple(i, s, connections[i]) })
            },
            enabled = problems.isEmpty() && ruleAdvice.none { it.blocking },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        ) { Text("Start Match", style = MaterialTheme.typography.titleMedium) }
    }
}

/** House rules and the Turn Timer, collapsed until opened so the seat list stays in view. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RulesSection(preset: com.cardgames.core.catalog.PresetMetadata, ruleset: com.cardgames.core.model.Ruleset, loc: String, onChange: (com.cardgames.core.model.Ruleset) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // Only house rules that change play for this preset.
    val specs = remember(preset.id) { com.cardgames.core.model.HouseRuleAdvisor.visibleSpecs(preset) }
    val turnBased = preset.playTempo == com.cardgames.core.model.PlayTempo.TURN_BASED
    if (specs.isEmpty() && !turnBased) return
    OutlinedButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
        Text(if (open) "Hide house rules" else "House rules" + (if (specs.isNotEmpty()) " (${specs.size})" else "") + (if (turnBased) " and Turn Timer" else ""))
    }
    if (!open) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (spec in specs) {
                val current = ruleset.houseRules[spec.key] ?: spec.defaultValue
                Text(com.cardgames.core.model.HouseRuleFormatter.formatRuleTitle(spec, loc), fontWeight = FontWeight.SemiBold)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (value in spec.allowedValues) {
                        androidx.compose.material3.FilterChip(
                            selected = value == current,
                            onClick = { onChange(ruleset.withHouseRule(spec.key, value)) },
                            label = { Text(com.cardgames.core.model.HouseRuleFormatter.formatOptionLabel(spec, value, loc)) }
                        )
                    }
                }
                Text(
                    com.cardgames.core.model.HouseRuleFormatter.explainSelection(spec, current, loc),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (turnBased) {
                Text(com.cardgames.core.catalog.GameplayLocalization.ui("turnTimerLabel", loc), fontWeight = FontWeight.SemiBold)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (secs in com.cardgames.core.catalog.BalanceHouseRules.TURN_TIMER_CHOICES) {
                        val t = ruleset.turnTimer
                        androidx.compose.material3.FilterChip(
                            selected = if (secs == 0) !t.enabled else t.enabled && t.secondsPerTurn == secs,
                            onClick = { onChange(ruleset.copy(turnTimer = t.copy(enabled = secs > 0, secondsPerTurn = if (secs > 0) secs else 30))) },
                            label = { Text(if (secs == 0) com.cardgames.core.catalog.GameplayLocalization.ui("timerOff", loc) else "${secs}s") }
                        )
                    }
                }
                Text(
                    "When a live Player's time runs out, the host plays a safe move for them. Turn-code Players aren't timed.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

private fun startHub(app: WebAppState, screen: WebScreen.Lobby, seats: List<Triple<Int, LobbySeat, ConnectionKind?>>) {
    val me = app.profile.publicKeyHex
    val built = seats.map { (i, s, kind) ->
        Seat(
            seatIndex = i,
            peerId = if (i == 0 && kind?.isLocal == true) me else "seat-$i",
            displayName = if (s.isAi) s.name else BotIdentityCatalog.sanitizeHumanName(s.name, "Player ${i + 1}"),
            isAi = s.isAi,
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
    session.learnerOverlay = screen.overlay
    app.open(WebScreen.Table(session))
    val party = app.party?.takeIf { it.isHost }
    if (party != null) {
        seats.forEach { (i, s, kind) -> if (kind == ConnectionKind.RELAY_ROOM_CODE) s.playerId?.let { session.reserveSeat(i, it) } }
        party.hostTable(session)
    } else if (connections.values.any { !it.isLocal }) session.showConnections = true
}

@Composable
fun ConnectionPicker(current: ConnectionKind?, options: List<ConnectionKind>, tempo: com.cardgames.core.model.PlayTempo, onPick: (ConnectionKind) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Text(current?.let { "${it.bucket.label}: ${it.label}" } ?: "Choose a connection")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (bucket in ConnectionBucket.entries) {
                val inBucket = options.filter { it.bucket == bucket }
                if (inBucket.isEmpty()) continue
                Text(bucket.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                inBucket.forEach { kind ->
                    DropdownMenuItem(
                        text = { Text(kind.label + if (kind.isLatencySensitiveIn(tempo)) "  (latency-sensitive)" else "") },
                        onClick = { onPick(kind); open = false }
                    )
                }
                HorizontalDivider()
            }
        }
    }
    if (current != null && current.isLatencySensitiveIn(tempo)) {
        AssistChip(onClick = {}, label = { Text("Latency-sensitive: the host judges races by arrival order") })
    }
}

// ---- Join ----------------------------------------------------------------------------------

@Composable
fun JoinScreen(app: WebAppState, screen: WebScreen.Join, wide: Boolean) {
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
        Page("Join a table", onBack = null) {
            OutlinedTextField(value = name, onValueChange = { name = it.take(24) }, label = { Text("Your name") }, singleLine = true, modifier = Modifier.fillMaxWidth())

            status?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            PageSection("Remote: relay room code") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = room, onValueChange = { room = it.uppercase().take(8) }, label = { Text("Room code") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(onClick = {
                        saveName()
                        status = "Connecting to the relay…"
                        joinRelay(app, room) { status = it }
                    }, enabled = room.length >= 4, modifier = Modifier.heightIn(min = 48.dp)) { Text("Join") }
                }
            }

            PageSection("Remote: browser direct invite") {
                OutlinedTextField(value = offer, onValueChange = {
                    val next = it.trim()
                    if (next != offer) { answerAttempt++; answerCode = null; status = null }
                    offer = next
                }, label = { Text("Invite code (or open the invite link)") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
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
                }, enabled = offer.length > 20, modifier = Modifier.heightIn(min = 48.dp)) { Text("Accept invite") }
                answerCode?.let { CodeBlock("Reply code for the host", it) }
            }

            PageSection("Turn code (messenger, QR, NFC)") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = turn, onValueChange = { turn = it }, label = { Text("Paste a turn code or link") }, maxLines = 2, modifier = Modifier.weight(1f))
                    Button(onClick = { saveName(); app.openTurnCode(turn) }, enabled = MessageTurnCodec.extractCode(turn) != null, modifier = Modifier.heightIn(min = 48.dp)) { Text("Open") }
                }
                // A tag read or QR scan after leaving Join must not open anything.
                DisposableEffect(Unit) { onDispose { nfcCancel(); scanCancel() } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (scanAvailable()) OutlinedButton(onClick = { scanQr { text -> if (text.isNotBlank()) app.handleScanned(text) } }) { Text("Scan QR") }
                    if (nfcAvailable()) OutlinedButton(onClick = { status = "Hold the phone to the NFC tag…"; nfcRead { text -> if (text.isNotBlank()) app.handleScanned(text) else status = "No NFC tag read." } }) { Text("Tap NFC") }
                }
                SoundListen { saveName(); app.openTurnCode(it) }
            }

            UseAsTvCard(app)

            PageSection("Same Wi-Fi") {
                Text(
                    "With an Android host, open the address the Android app shows under Wi-Fi Browser Host. " +
                        "That page runs from the phone itself, no internet needed.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

/** A scanned QR or NFC payload can be any of our links or a bare code. */
fun WebAppState.handleScanned(text: String) {
    when {
        MessageTurnCodec.extractCode(text) != null -> openTurnCode(text)
        text.contains("#join=") -> open(WebScreen.Join(roomCode = text.substringAfter("#join=").take(8).uppercase()))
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
        onStatus("Connected. Waiting for the host to seat you…")
        link.send(peerId, TableMessage.PeerHello(roomCode = (link as? RelayLink)?.roomCode.orEmpty(), peerId = app.profile.publicKeyHex, displayName = app.profile.displayName))
    }

    override fun onPeerDisconnected(link: PeerLink, peerId: String) {
        val s = session
        if (s != null) s.onDisconnected() else if (isCurrent(link)) onStatus("The host left.")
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
                app.open(WebScreen.Table(s))
            }
            is TableMessage.SeatBotTakeover -> if (message.seatIndex == -1) {
                // Leave the room, so a place stays free for the Player the Seat is waiting for.
                link.close()
                onStatus("The host has no free room-code Seat for you.")
                onNoSeat()
            }
            // The code was a TV's party code, not a table's.
            is TableMessage.PartyState -> (link as? RelayLink)?.roomCode?.let { app.joinParty(it) }
            else -> Unit
        }
    }

    override fun onStatus(link: PeerLink, status: String) {
        if (session != null || isCurrent(link)) onStatus(status)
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

@Composable
fun CodeBlock(title: String, code: String, link: String? = null) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, fontWeight = FontWeight.Bold)
            val payload = link ?: code
            if (payload.length <= 4000) QrCodeView(payload = payload, caption = "Scan with the other device")
            var showFull by remember(payload) { mutableStateOf(false) }
            var copyNote by remember(payload) { mutableStateOf<String?>(null) }
            SelectionContainer {
                Text(if (!showFull && payload.length > 160) payload.take(150) + "…" else payload, style = MaterialTheme.typography.bodySmall)
            }
            if (payload.length > 160) {
                TextButton(onClick = { showFull = !showFull }) { Text(if (showFull) "Show less" else "Show the full code to select") }
            }
            val copied: (Boolean) -> Unit = { ok ->
                copyNote = if (ok) "Copied" else "Couldn't copy. Show the full code and select it instead."
                if (!ok) showFull = true
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { Browser.copyToClipboard(payload, copied) }) { Text("Copy") }
                OutlinedButton(onClick = { Browser.shareOrCopy(title, payload) { result ->
                    when (result) {
                        Browser.ShareResult.COPIED -> copied(true)
                        Browser.ShareResult.FAILED -> copied(false)
                        Browser.ShareResult.SHARED, Browser.ShareResult.CANCELLED -> Unit
                    }
                } }) { Text("Share") }
                if (nfcAvailable() && link != null) OutlinedButton(onClick = { nfcWrite(link) {} }) { Text("Write NFC tag") }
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

    Column(Modifier.fillMaxSize()) {
        session.banner?.let { b ->
            Text(
                b,
                modifier = Modifier.fillMaxWidth().padding(8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.tertiary,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        if (hub != null && hub.isTableOnly && snap.dealComplete && snap.matchWinnerHeadline == null) {
            // No Seat plays on this screen, so the Hub starts the next Deal itself.
            Button(onClick = { session.validationMessage = hub.startNextDealAsHub() }, modifier = Modifier.padding(8.dp)) {
                Text("Start the next Deal")
            }
        }
        if (turnGuest != null && turnGuest.turnFinished) {
            val heading = when (turnGuest.replyStatus) {
                TableMatchController.MirrorReplyStatus.AWAITS_FOLLOW_UP ->
                    "Send this reply to ${turnGuest.packet.senderName}, then open their next code to finish your turn"
                TableMatchController.MirrorReplyStatus.UNKNOWN ->
                    "Reply ready — send this reply to ${turnGuest.packet.senderName} and open their next code if a follow-up choice is needed"
                TableMatchController.MirrorReplyStatus.TURN_DONE ->
                    "Your turn is done. Send this reply to ${turnGuest.packet.senderName}"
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
                lastCalloutBanner = null,
                validationMessage = session.validationMessage,
                seatSnapshots = seatSnapshots,
                onToggleCardSelection = { session.toggleCard(it) },
                onPlaySelected = { session.playSelected() },
                onTriggerAction = { session.triggerAction(snap.viewingSeatIndex, it) },
                onTriggerSeatAction = { seat, act -> session.triggerAction(seat, act) },
                onPlaySeatCard = { seat, card -> session.playSeatCard(seat, card) },
                onConfirmPrivacyHandoff = { session.confirmHandoff() },
                onCycleSkin = {
                    val all = com.cardgames.core.model.RegionalSuitSkin.entries
                    app.skin = all[(all.indexOf(app.skin) + 1) % all.size]
                },
                aiPaceMs = aiPace,
                onSelectAiPaceMs = { aiPace = it; WebPrefs.aiPaceMs = it },
                onEmitCallout = {},
                onDismissValidation = { session.validationMessage = null },
                onExplainIllegalCard = { session.validationMessage = it },
                onPauseAndExit = { app.open(if (app.party != null) WebScreen.Party() else WebScreen.Home) },
                turnSecondsRemaining = secondsLeft,
                turnTimerTotalSeconds = if (timer.enabled) timer.secondsPerTurn else null,
                onToggleAfkBot = null,
                isNetworked = session.isNetworked,
                onOpenSyncMethods = hub?.let { { it.showConnections = true } },
                onSendTurn = hub?.takeIf { it.turnCodeSeatOnTurn() != null }?.let { h -> { sendCode = h.buildTurnCode() } },
                onImportTurn = hub?.takeIf { it.turnCodeSeatOnTurn() != null }?.let { { showImport = true } },
                pendingTurnSyncPrompt = hub?.turnCodeSeatOnTurn() != null,
                activeSyncMode = if (hub?.turnCodeSeatOnTurn() != null) PlayMode.SMS_MMS_RCS else null
            )
        }
    }

    if (hub != null && hub.showConnections) ConnectionsDialog(hub) { hub.showConnections = false }
    hub?.handoffNotice?.let { msg ->
        AlertDialog(onDismissRequest = { hub.handoffNotice = null }, confirmButton = { TextButton(onClick = { hub.handoffNotice = null }) { Text("OK") } }, text = { Text(msg) })
    }
    sendCode?.let { code ->
        AlertDialog(
            onDismissRequest = { sendCode = null },
            confirmButton = { TextButton(onClick = { sendCode = null }) { Text("Done") } },
            title = { Text("Send this turn") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { CodeBlock("Turn for the Player on turn", code, link = hub?.turnLink(code)) } }
        )
    }
    if (showImport && hub != null) {
        var text by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text("Import their reply") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Reply code") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                    DisposableEffect(Unit) { onDispose { nfcCancel(); scanCancel() } }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (scanAvailable()) OutlinedButton(onClick = { scanQr { if (it.isNotBlank()) text = it } }) { Text("Scan QR") }
                        if (nfcAvailable()) OutlinedButton(onClick = { nfcRead { if (it.isNotBlank()) text = it } }) { Text("Tap NFC") }
                    }
                    SoundListen { heard ->
                        error = hub.importTurnCode(heard)
                        if (error == null) showImport = false
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    error = hub.importTurnCode(text)
                    if (error == null) showImport = false
                }) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { showImport = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun ConnectionsDialog(hub: HubSession, onDismiss: () -> Unit) {
    @Suppress("UNUSED_EXPRESSION") hub.tick
    val options = remember(hub.tempo) { hubConnectionsFor(hub.tempo) }
    var refusal by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Connections") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val statuses = hub.statuses()
                if (statuses.any { it.kind == ConnectionKind.RELAY_ROOM_CODE }) {
                    LaunchedEffect(Unit) { hub.ensureRelayRoom() }
                    val code = hub.relayRoomCode
                    when {
                        code != null -> CodeBlock("Room code $code", code, link = "${Browser.siteBase()}#join=$code")
                        hub.relayError != null -> {
                            Text("Relay: ${hub.relayError}", color = MaterialTheme.colorScheme.error)
                            OutlinedButton(onClick = { hub.ensureRelayRoom() }) { Text("Try again") }
                        }
                        else -> Text("Opening a relay room…")
                    }
                }
                statuses.forEach { st ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Seat ${st.seatIndex + 1}: ${st.name}", fontWeight = FontWeight.Bold)
                            Text("${st.kind.bucket.label} · ${st.kind.label} · ${st.state}", style = MaterialTheme.typography.bodySmall)
                            st.pending?.let { Text("Switching to ${it.label} at this Seat's next Safe Point", style = MaterialTheme.typography.bodySmall) }
                            hub.relaySafetyCode(st.seatIndex)?.let { Text("Safety code $it: compare it with ${st.name} out loud", style = MaterialTheme.typography.bodySmall) }
                            if (st.kind == ConnectionKind.BROWSER_DIRECT_INVITE && st.state != "Connected") {
                                val offer = hub.rtcOffers[st.seatIndex]
                                if (offer == null) {
                                    OutlinedButton(onClick = { hub.createRtcInvite(st.seatIndex) }) { Text("Create invite") }
                                } else {
                                    CodeBlock("Invite for ${st.name}", offer, link = "${Browser.siteBase()}#rtc=$offer")
                                    var answer by remember(st.seatIndex) { mutableStateOf("") }
                                    var result by remember(st.seatIndex) { mutableStateOf<String?>(null) }
                                    OutlinedTextField(value = answer, onValueChange = { answer = it.trim() }, label = { Text("Their reply code") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
                                    Button(onClick = { hub.completeRtcInvite(st.seatIndex, answer) { ok -> result = if (ok) "Connecting…" else "That reply didn't match this invite." } }) { Text("Connect") }
                                    result?.let { Text(it) }
                                }
                            }
                            if (!st.kind.isLocal) {
                                val held = st.state == "AI is holding this Seat"
                                OutlinedButton(onClick = { hub.letAiHold(st.seatIndex, !held) }) { Text(if (held) "Give the Seat back" else "Let an AI hold the Seat") }
                                if (hub.hasPlayer(st.seatIndex)) {
                                    OutlinedButton(onClick = { hub.releaseSeat(st.seatIndex) }) { Text("Let someone else take this Seat") }
                                }
                            }
                            ConnectionPicker(st.pending ?: st.kind, options, hub.tempo) { to -> refusal = hub.requestSwitch(st.seatIndex, to) }
                        }
                    }
                }
                refusal?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                hub.joinNotice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                hub.turnReplyNotice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val log = hub.switcher.log
                if (log.isNotEmpty()) {
                    Text("Connection log", fontWeight = FontWeight.Bold)
                    log.takeLast(12).forEach { e ->
                        val who = if (e.seatIndex >= 0) "Seat ${e.seatIndex + 1}" else "Table"
                        Text("$who: ${e.note}" + (e.to?.let { " (${it.label})" } ?: ""), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    )
}

// ---- Settings, about & licenses -------------------------------------------------------------

/** A single-choice group of chips that screen readers hear as radio buttons with a group label. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceChips(label: String, options: List<T>, selected: T, optionLabel: (T) -> String, onSelect: (T) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    FlowRow(
        modifier = Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(option) },
                label = { Text(optionLabel(option)) },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).semantics { role = Role.RadioButton; this.selected = isSelected }
            )
        }
    }
}

@Composable
fun SettingsScreen(app: WebAppState, wide: Boolean, onLanguage: () -> Unit) {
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
        val text = Browser.fetchText("licenses/$name") ?: "Couldn't load $name."
        licenseText = name to text
    }
    WebShell(app, wide) {
        Page("Settings", onBack = null) {
            PageSection(strings.accessibilityAndDisplay) {
                ChoiceChips(
                    label = strings.themeAppearance,
                    options = AppThemeMode.entries,
                    selected = display.themeMode,
                    optionLabel = {
                        when (it) {
                            AppThemeMode.SYSTEM -> GameplayLocalization.settings("themeSystem", lang)
                            AppThemeMode.DARK -> GameplayLocalization.settings("themeDark", lang)
                            AppThemeMode.LIGHT -> GameplayLocalization.settings("themeLight", lang)
                        }
                    },
                    onSelect = { app.updateDisplay(display.copy(themeMode = it)) }
                )
                AccessibleSwitchRow(
                    title = strings.highContrastMode,
                    subtitle = GameplayLocalization.settings("highContrastSub", lang) +
                        if (display.highContrast == null) " Following your browser's contrast setting." else "",
                    checked = display.highContrast ?: browserWantsContrast,
                    onCheckedChange = { app.updateDisplay(display.copy(highContrast = it)) }
                )
                HorizontalDivider()
                AccessibleSwitchRow(
                    title = strings.reduceMotion,
                    subtitle = GameplayLocalization.settings("reduceMotionSub", lang) +
                        if (Browser.prefersReducedMotion()) " Your browser already asks for less motion." else "",
                    checked = display.reduceMotion || Browser.prefersReducedMotion(),
                    onCheckedChange = { app.updateDisplay(display.copy(reduceMotion = it)) }
                )
                HorizontalDivider()
                ChoiceChips(
                    label = "Text size",
                    options = WebDisplayPrefs.TEXT_SCALES,
                    selected = display.textScale,
                    optionLabel = { "${(it * 100).roundToInt()}%" },
                    onSelect = { app.updateDisplay(display.copy(textScale = it)) }
                )
                Text(
                    "Sample: The Ace of Spades takes the trick.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider()
                val colorblind = display.skin == RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST || display.skin == RegionalSuitSkin.FOUR_COLOR_TOURNAMENT
                AccessibleSwitchRow(
                    title = strings.colorblindSuits,
                    subtitle = GameplayLocalization.settings("colorblindSub", lang),
                    checked = colorblind,
                    onCheckedChange = { on ->
                        app.updateDisplay(display.copy(skin = if (on) RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST else RegionalSuitSkin.FRENCH_CLASSIC))
                    }
                )
                ChoiceChips(
                    label = GameplayLocalization.settings("regionalSuitSkin", lang),
                    options = RegionalSuitSkin.entries,
                    selected = display.skin,
                    optionLabel = { skin ->
                        val fallback = skin.name.lowercase().split("_").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
                        GameplayLocalization.skinName(skin.name, lang, fallback)
                    },
                    onSelect = { app.updateDisplay(display.copy(skin = it)) }
                )
                ChoiceChips(
                    label = GameplayLocalization.settings("tableFeltTheme", lang),
                    options = TableFeltTheme.entries,
                    selected = display.felt,
                    optionLabel = { GameplayLocalization.feltThemeName(it.name, lang, it.defaultLabel) },
                    onSelect = { app.updateDisplay(display.copy(felt = it)) }
                )
                ChoiceChips(
                    label = GameplayLocalization.settings("cardBackPattern", lang),
                    options = CardBackPattern.entries,
                    selected = display.cardBack,
                    optionLabel = { GameplayLocalization.cardBackName(it.name, lang, it.defaultLabel) },
                    onSelect = { app.updateDisplay(display.copy(cardBack = it)) }
                )
            }

            PageSection(strings.language) {
                OutlinedButton(onClick = onLanguage, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(AppIcons.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(locale.nativeLabel)
                }
            }

            PageSection("Table") {
                ChoiceChips(
                    label = GameplayLocalization.settings("paceLabel", lang),
                    options = listOf(750L, 380L, 120L),
                    selected = aiPace,
                    optionLabel = {
                        when (it) {
                            750L -> GameplayLocalization.settings("paceRelaxed", lang)
                            120L -> GameplayLocalization.settings("paceFast", lang)
                            else -> GameplayLocalization.settings("paceNormal", lang)
                        }
                    },
                    onSelect = { aiPace = it; WebPrefs.aiPaceMs = it }
                )
                AccessibleSwitchRow(
                    title = strings.tableSoundEffects,
                    subtitle = GameplayLocalization.settings("soundSub", lang),
                    checked = sound,
                    onCheckedChange = { sound = it; WebPrefs.soundEnabled = it }
                )
            }

            PageSection("Connection") {
                OutlinedTextField(
                    value = relayUrl,
                    onValueChange = { relayUrl = it; relaySaved = false; relaySaveFailed = false },
                    label = { Text("Relay address (wss://)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = {
                        // Keep what the player typed if the browser won't store it.
                        relaySaveFailed = !WebPrefs.saveRelayUrl(relayUrl)
                        relaySaved = !relaySaveFailed
                        if (relaySaved) relayUrl = WebPrefs.relayUrl
                    }) { Text("Save relay address") }
                    if (relaySaveFailed) {
                        Text(
                            "This browser didn't save the address (private browsing or storage turned off).",
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                    if (relaySaved) {
                        Text("Saved", color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                }
                Text("Your Player ID: ${app.profile.publicKeyHex.take(16)}…", style = MaterialTheme.typography.bodySmall)
            }

            PageSection("About & licenses") {
                Text(
                    "Multiplayer Card Games for the web, built from the same Kotlin game engine and Compose screens as the Android app. " +
                        "Free, no ads, no accounts. Your identity key stays in this browser.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "Game code: MIT License, Multiplayer Card Games Contributors.\n" +
                        "Fraunces and Plus Jakarta Sans fonts: SIL Open Font License 1.1 (see their authors in NOTICE).\n" +
                        "Kotlin, kotlinx.coroutines, Compose Multiplatform, Skiko and Jetpack Compose: Apache License 2.0, " +
                        "JetBrains s.r.o., the Android Open Source Project and their contributors.\n" +
                        "Skia (inside Skiko): BSD 3-Clause, Google LLC.\n" +
                        "WebRTC direct invites use Google's public STUN server only to discover your public address; no game data passes through it.",
                    style = MaterialTheme.typography.bodySmall
                )
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("WEB-NOTICES.txt", "LICENSE.txt", "NOTICE.txt", "THIRD_PARTY_LICENSES.md", "OFL-1.1.txt", "APACHE-2.0.txt", "BSD-3-Clause.txt").forEach { name ->
                        AssistChip(
                            onClick = { licenseText = name to "Loading…" },
                            label = { Text(name) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                    }
                }
                TextButton(onClick = { Browser.openUrl("${Browser.siteBase()}download/") }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Download for Windows, Mac and Linux")
                    Spacer(Modifier.width(6.dp))
                    Icon(AppIcons.OpenInNew, contentDescription = "(opens in a new tab)", modifier = Modifier.size(16.dp))
                }
                TextButton(onClick = { Browser.openUrl("${Browser.siteBase()}privacy-policy.html") }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Privacy policy")
                    Spacer(Modifier.width(6.dp))
                    Icon(AppIcons.OpenInNew, contentDescription = "(opens in a new tab)", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
    licenseText?.let { (name, text) ->
        AlertDialog(
            onDismissRequest = { licenseText = null },
            confirmButton = { TextButton(onClick = { licenseText = null }) { Text("Close") } },
            title = { Text(name) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { SelectionContainer { Text(text, style = MaterialTheme.typography.bodySmall) } } }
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
