package com.cardgames.web

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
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

@Composable
fun WebShell(app: WebAppState, onLanguage: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { content() }
        NavigationBar {
            NavigationBarItem(
                selected = app.screen == WebScreen.Home,
                onClick = { app.open(WebScreen.Home) },
                icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                label = { Text("Play") }
            )
            NavigationBarItem(
                selected = app.screen == WebScreen.Browse,
                onClick = { app.open(WebScreen.Browse) },
                icon = { Icon(Icons.Filled.Search, contentDescription = null) },
                label = { Text("Browse") }
            )
            NavigationBarItem(
                selected = false,
                onClick = { app.open(WebScreen.Join()) },
                icon = { Icon(Icons.Filled.Share, contentDescription = null) },
                label = { Text("Join") }
            )
            NavigationBarItem(
                selected = app.screen == WebScreen.About,
                onClick = { app.open(WebScreen.About) },
                icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                label = { Text("About") }
            )
        }
    }
}

@Composable
private fun Page(title: String, onBack: (() -> Unit)?, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) TextButton(onClick = onBack) { Text("‹ Back") }
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            content()
        }
    }
}

// ---- Lobby: per-Seat connections ------------------------------------------------------------

private class LobbySeat(name: String, isAi: Boolean, kind: ConnectionKind?) {
    var name by mutableStateOf(name)
    var isAi by mutableStateOf(isAi)
    var kind by mutableStateOf(kind)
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

    val connections = seats.withIndex().filter { !it.value.isAi && it.value.kind != null }.associate { it.index to it.value.kind!! }
    val problems = SeatConnectionPolicy.validate(
        humanSeats = seats.withIndex().filter { !it.value.isAi }.map { it.index }.toSet(),
        aiSeats = seats.withIndex().filter { it.value.isAi }.map { it.index }.toSet(),
        connections = connections,
        tempo = tempo
    ).map { it.message } + listOfNotNull(
        "Local Seats on one screen must all use Pass-and-Play or all use Split Table."
            .takeIf { connections.values.filter { it.isLocal }.toSet().size > 1 }
    )

    Page(preset.displayName, onBack = { app.open(WebScreen.Home) }) {
        Text(preset.summary, style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = myName,
            onValueChange = { myName = it.take(24); seats.firstOrNull()?.name = myName },
            label = { Text("Your name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Players: $seatCount")
            OutlinedButton(onClick = { seatCount-- }, enabled = seatCount > preset.minPlayers) { Text("−") }
            OutlinedButton(onClick = { seatCount++ }, enabled = seatCount < preset.maxPlayers) { Text("+") }
        }
        Text(
            "Pick how each human Player connects. Local means this device; Same-room and Remote Players join from their own device. " +
                "You can change a Seat's connection mid-Match; it takes effect at that Seat's next Safe Point.",
            style = MaterialTheme.typography.bodySmall
        )
        seats.forEachIndexed { index, seat ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Seat ${index + 1}", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text(if (seat.isAi) "AI" else "Human")
                        Switch(checked = !seat.isAi, onCheckedChange = { human ->
                            seat.isAi = !human
                            seat.kind = if (human) (seat.kind ?: ConnectionKind.PASS_AND_PLAY) else null
                            if (human && BotIdentityCatalog.isBotDisplayName(seat.name)) seat.name = "Player ${index + 1}"
                            if (!human) seat.name = BotIdentityCatalog.nextRandomBotName(seats.map { it.name }.toSet())
                        })
                    }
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
        RulesSection(preset, ruleset, localeCode) { ruleset = it }
        problems.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = {
                app.profile = app.profile.copy(displayName = BotIdentityCatalog.sanitizeHumanName(myName, "Player"))
                WebPrefs.saveProfile(app.profile)
                startHub(app, screen.copy(ruleset = ruleset), seats.mapIndexed { i, s -> Triple(i, s, connections[i]) })
            },
            enabled = problems.isEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Start Match") }
    }
}

/** House rules and the Turn Timer, collapsed until opened so the seat list stays in view. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RulesSection(preset: com.cardgames.core.catalog.PresetMetadata, ruleset: com.cardgames.core.model.Ruleset, loc: String, onChange: (com.cardgames.core.model.Ruleset) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val specs = preset.houseRuleSpecs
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
                    for (secs in listOf(0, 15, 30, 60)) {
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
    if (connections.values.any { !it.isLocal }) session.showConnections = true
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
fun JoinScreen(app: WebAppState, screen: WebScreen.Join) {
    var name by remember { mutableStateOf(app.profile.displayName) }
    var room by remember { mutableStateOf(screen.roomCode.orEmpty()) }
    var offer by remember { mutableStateOf(screen.rtcOffer.orEmpty()) }
    var turn by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var answerCode by remember { mutableStateOf<String?>(null) }

    fun saveName() {
        app.profile = app.profile.copy(displayName = BotIdentityCatalog.sanitizeHumanName(name, "Player"))
        WebPrefs.saveProfile(app.profile)
    }

    Page("Join a table", onBack = { app.open(WebScreen.Home) }) {
        OutlinedTextField(value = name, onValueChange = { name = it.take(24) }, label = { Text("Your name") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        Text("Remote: relay room code", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = room, onValueChange = { room = it.uppercase().take(8) }, label = { Text("Room code") }, singleLine = true, modifier = Modifier.weight(1f))
            Button(onClick = {
                saveName()
                status = "Connecting to the relay…"
                joinRelay(app, room) { status = it }
            }, enabled = room.length >= 4) { Text("Join") }
        }

        Text("Remote: browser direct invite", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(value = offer, onValueChange = { offer = it.trim() }, label = { Text("Invite code (or open the invite link)") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            saveName()
            status = "Preparing your reply code…"
            joinRtc(app, offer, onAnswer = { answerCode = it; status = if (it == null) "That invite didn't work." else "Send this reply code back to the host." }, onStatus = { status = it })
        }, enabled = offer.length > 20) { Text("Accept invite") }
        answerCode?.let { CodeBlock("Reply code for the host", it) }

        Text("Turn code (messenger, QR, NFC)", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = turn, onValueChange = { turn = it }, label = { Text("Paste a turn code or link") }, maxLines = 2, modifier = Modifier.weight(1f))
            Button(onClick = { saveName(); app.openTurnCode(turn) }, enabled = MessageTurnCodec.extractCode(turn) != null) { Text("Open") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (scanAvailable()) OutlinedButton(onClick = { scanQr { text -> if (text.isNotBlank()) app.handleScanned(text) } }) { Text("Scan QR") }
            if (nfcAvailable()) OutlinedButton(onClick = { status = "Hold the phone to the NFC tag…"; nfcRead { text -> if (text.isNotBlank()) app.handleScanned(text) else status = "No NFC tag read." } }) { Text("Tap NFC") }
        }
        SoundListen { saveName(); app.openTurnCode(it) }
        Text(
            "Same Wi-Fi with an Android host: open the address the Android app shows under Wi-Fi Browser Host. " +
                "That page runs from the phone itself, no internet needed.",
            style = MaterialTheme.typography.bodySmall
        )
        status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
    }
}

/** A scanned QR or NFC payload can be any of our links or a bare code. */
fun WebAppState.handleScanned(text: String) {
    when {
        MessageTurnCodec.extractCode(text) != null -> openTurnCode(text)
        text.contains("#join=") -> open(WebScreen.Join(roomCode = text.substringAfter("#join=").take(8).uppercase()))
        text.contains("#rtc=") -> open(WebScreen.Join(rtcOffer = text.substringAfter("#rtc=")))
        text.startsWith(RtcLink.OFFER_PREFIX) -> open(WebScreen.Join(rtcOffer = text))
        text.length in 4..8 -> open(WebScreen.Join(roomCode = text.uppercase()))
        else -> notice = "That code isn't one this app understands."
    }
}

/** Wires a live link to a [GuestSession] once the Hub's first resync arrives. */
private class GuestWiring(val app: WebAppState, val onStatus: (String) -> Unit) : LinkListener {
    var session: GuestSession? = null
    var hubPeer: String = ""

    override fun onPeerConnected(link: PeerLink, peerId: String) {
        hubPeer = peerId
        onStatus("Connected. Waiting for the host to seat you…")
        link.send(peerId, TableMessage.PeerHello(roomCode = (link as? RelayLink)?.roomCode.orEmpty(), peerId = app.profile.publicKeyHex, displayName = app.profile.displayName))
    }

    override fun onPeerDisconnected(link: PeerLink, peerId: String) {
        session?.onDisconnected() ?: onStatus("The host left.")
    }

    override fun onMessage(link: PeerLink, peerId: String, message: TableMessage) {
        val existing = session
        if (existing != null) {
            existing.onMessage(message)
            return
        }
        when (message) {
            is TableMessage.ResyncState -> {
                val preset = app.registry.getPreset(message.presetId) ?: return onStatus("The host is playing a game this version doesn't know.")
                val s = GuestSession(app.profile, app.registry, link, peerId, message, preset)
                session = s
                app.open(WebScreen.Table(s))
            }
            is TableMessage.SeatBotTakeover -> if (message.seatIndex == -1) onStatus("The host has no free room-code Seat for you.")
            else -> Unit
        }
    }

    override fun onStatus(link: PeerLink, status: String) = onStatus(status)
}

private fun joinRelay(app: WebAppState, room: String, onStatus: (String) -> Unit) {
    val wiring = GuestWiring(app, onStatus)
    val link = RelayLink(WebPrefs.relayUrl, app.profile, wiring)
    link.join(room, onJoined = { onStatus("In room $it. Securing the connection…") }, onError = { onStatus(it) })
}

private fun joinRtc(app: WebAppState, offer: String, onAnswer: (String?) -> Unit, onStatus: (String) -> Unit) {
    val wiring = GuestWiring(app, onStatus)
    RtcLink.acceptOffer(offer, wiring) { _, answer -> onAnswer(answer) }
}

@Composable
fun CodeBlock(title: String, code: String, link: String? = null) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, fontWeight = FontWeight.Bold)
            val payload = link ?: code
            if (payload.length <= 4000) QrCodeView(payload = payload, caption = "Scan with the other device")
            SelectionContainer { Text(if (payload.length > 160) payload.take(150) + "…" else payload, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { Browser.copyToClipboard(payload) }) { Text("Copy") }
                OutlinedButton(onClick = { if (!Browser.share(title, payload)) Browser.copyToClipboard(payload) }) { Text("Share") }
                if (nfcAvailable() && link != null) OutlinedButton(onClick = { nfcWrite(link) {} }) { Text("Write NFC tag") }
            }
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
    var showImport by remember { mutableStateOf(false) }
    var sendCode by remember { mutableStateOf<String?>(null) }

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
            Text(b, modifier = Modifier.fillMaxWidth().padding(8.dp), color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodyMedium)
        }
        if (turnGuest != null && turnGuest.turnFinished) {
            CodeBlock("Your turn is done. Send this reply to ${turnGuest.packet.senderName}", remember(session.tick) { turnGuest.replyCode() })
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
                onPauseAndExit = { app.open(WebScreen.Home) },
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
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { CodeBlock("Turn for the Player on turn", code, link = hub!!.turnLink(code)) } }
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
                            }
                            ConnectionPicker(st.pending ?: st.kind, options, hub.tempo) { to -> refusal = hub.requestSwitch(st.seatIndex, to) }
                        }
                    }
                }
                refusal?.let { Text(it, color = MaterialTheme.colorScheme.error) }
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

// ---- About & licenses ----------------------------------------------------------------------

@Composable
fun AboutScreen(app: WebAppState) {
    var licenseText by remember { mutableStateOf<Pair<String, String>?>(null) }
    var relayUrl by remember { mutableStateOf(WebPrefs.relayUrl) }
    var sound by remember { mutableStateOf(WebPrefs.soundEnabled) }
    LaunchedEffect(licenseText?.first) {
        val (name, _) = licenseText ?: return@LaunchedEffect
        val text = Browser.fetchText("licenses/$name") ?: "Couldn't load $name."
        licenseText = name to text
    }
    WebShell(app, onLanguage = {}) {
        Page("About & licenses", onBack = null) {
            Text(
                "Multiplayer Card Games for the web, built from the same Kotlin game engine and Compose screens as the Android app. " +
                    "Free, no ads, no accounts. Your identity key stays in this browser.",
                style = MaterialTheme.typography.bodyMedium
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sound", modifier = Modifier.weight(1f))
                Switch(checked = sound, onCheckedChange = { sound = it; WebPrefs.soundEnabled = it })
            }
            OutlinedTextField(value = relayUrl, onValueChange = { relayUrl = it }, label = { Text("Relay address (wss://)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { WebPrefs.relayUrl = relayUrl; relayUrl = WebPrefs.relayUrl }) { Text("Save relay address") }
            Text("Your Player ID: ${app.profile.publicKeyHex.take(16)}…", style = MaterialTheme.typography.bodySmall)

            HorizontalDivider()
            Text("Credits", style = MaterialTheme.typography.titleMedium)
            Text(
                "Game code: MIT License, Multiplayer Card Games Contributors.\n" +
                    "Fraunces and Plus Jakarta Sans fonts: SIL Open Font License 1.1 (see their authors in NOTICE).\n" +
                    "Kotlin, kotlinx.coroutines, Compose Multiplatform, Skiko and Jetpack Compose: Apache License 2.0, " +
                    "JetBrains s.r.o., the Android Open Source Project and their contributors.\n" +
                    "Skia (inside Skiko): BSD 3-Clause, Google LLC.\n" +
                    "WebRTC direct invites use Google's public STUN server only to discover your public address; no game data passes through it.",
                style = MaterialTheme.typography.bodySmall
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("WEB-NOTICES.txt", "LICENSE.txt", "NOTICE.txt", "THIRD_PARTY_LICENSES.md", "OFL-1.1.txt", "APACHE-2.0.txt", "BSD-3-Clause.txt").forEach { name ->
                    AssistChip(onClick = { licenseText = name to "Loading…" }, label = { Text(name) })
                }
            }
            Text("Privacy policy: ${Browser.siteBase()}privacy-policy.html", style = MaterialTheme.typography.bodySmall)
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

@JsFun("() => !!(window.mcgNfc && window.mcgNfc.available())")
external fun nfcAvailable(): Boolean

@JsFun("(text, cb) => window.mcgNfc.write(text, (ok) => cb(ok))")
external fun nfcWrite(text: String, cb: (Boolean) -> Unit)

@JsFun("(cb) => window.mcgNfc.read((t) => cb(t))")
external fun nfcRead(cb: (String) -> Unit)
