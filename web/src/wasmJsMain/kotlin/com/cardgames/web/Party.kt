package com.cardgames.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.LocalAppLocale
import com.cardgames.app.ui.PartyPlayerChip
import com.cardgames.app.ui.SelectableText
import com.cardgames.app.ui.TvScreen
import com.cardgames.app.ui.TvScreenState
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.model.BotIdentityCatalog
import com.cardgames.core.model.InviteLinkCodec
import com.cardgames.core.multiplayer.TvParty
import com.cardgames.core.multiplayer.TvPartyLink
import com.cardgames.core.protocol.TableMessage
import com.cardgames.web.net.LinkListener
import com.cardgames.web.net.PeerLink
import com.cardgames.web.net.RelayLink
import kotlinx.coroutines.delay

// TV party mode in the browser (docs/adr/0004): the phone's side, and this browser as the TV.

private const val PARTY_RETRY_MS = 3_000

/**
 * This phone's place in a TV party. It lasts across screens and tables, and comes back by itself when
 * the connection drops. The TV says who the host is and which table to join; the host's phone opens
 * tables with [hostTable], as their Hub.
 */
class PartyMember(private val app: WebAppState, val code: String) : LinkListener {
    /** What the TV last said, or null until it answers. */
    var state by mutableStateOf<TableMessage.PartyState?>(null)
        private set
    var connected by mutableStateOf(false)
        private set
    /** Set when the party is over (or was never there) and this phone has stopped trying. */
    var ended by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    /** True while the table on the TV has no Seat for this phone. */
    var tableFull by mutableStateOf(false)
        private set

    data class Guest(val name: String, val playerId: String)

    val isHost: Boolean get() = state?.youAreHost == true
    /** Everyone else who is here now, in join order. Known to the host only. */
    val guests: List<Guest>
        get() = state?.let { s ->
            s.playerNames.mapIndexedNotNull { i, name ->
                s.playerIds.getOrNull(i)?.takeIf { it.isNotBlank() && i != s.yourIndex }?.let { Guest(name, it) }
            }
        }.orEmpty()

    private var link: RelayLink? = null
    private var left = false
    /** The table this phone hosts for the party. */
    private var hosted: HubSession? = null
    private var hostedCode = ""
    /** The table this phone has gone to (or tried to), so repeated messages don't open it again. */
    private var joinedTable: String? = null

    init {
        Browser.setHash("party=$code")
        connect()
    }

    private fun connect() {
        val next = RelayLink(WebPrefs.relayUrl, app.profile, this)
        link = next
        next.join(code, onJoined = {}, onError = { err ->
            // Errors on an open connection (such as a rate limit) pass by themselves.
            if (left || link !== next || next.isOpen) return@join
            connected = false
            problem = err
            if (RelayLink.isRoomGone(err)) ended = true
            else retryLater(PARTY_RETRY_MS) { if (!left && link === next) connect() }
        })
    }

    private fun sendUpdate() {
        val tv = link?.hostPeerId ?: return
        link?.send(tv, TableMessage.PartyUpdate(app.profile.displayName, hostedCode, hosted?.preset?.id.orEmpty()))
    }

    override fun onPeerConnected(link: PeerLink, peerId: String) {
        if (link !== this.link) return
        connected = true
        problem = null
        sendUpdate()
    }

    override fun onPeerDisconnected(link: PeerLink, peerId: String) {
        if (link === this.link) connected = false
    }

    override fun onMessage(link: PeerLink, peerId: String, message: TableMessage) {
        if (link !== this.link || message !is TableMessage.PartyState || message.yourIndex < 0) return
        state = message
        if (message.youAreHost) {
            joinedTable = null
            return
        }
        val table = message.tableRoomCode
        when {
            table.isEmpty() -> {
                tableFull = false
                val wasAtTable = joinedTable != null && (app.screen as? WebScreen.Table)?.session is GuestSession
                joinedTable = null
                if (wasAtTable) app.open(WebScreen.Party())
            }
            table != joinedTable -> {
                // Don't pull a player out of a table of their own; the party screen offers the way over.
                val own = (app.screen as? WebScreen.Table)?.session as? HubSession
                if (own == null || own === hosted) joinTable()
            }
        }
    }

    /** Goes to the table on the TV. */
    fun joinTable() {
        val table = state?.tableRoomCode?.takeIf { it.isNotEmpty() } ?: return
        joinedTable = table
        tableFull = false
        joinRelay(app, table, onNoSeat = { tableFull = true }) { }
    }

    /** Shows [session] on the TV and sends the other phones to it, for as long as it is open. */
    fun hostTable(session: HubSession) {
        hosted = session
        hostedCode = ""
        session.onRelayRoom = { room ->
            if (hosted === session) {
                hostedCode = room
                sendUpdate()
            }
        }
        session.onClosed = {
            if (hosted === session) {
                hosted = null
                hostedCode = ""
                if (!left) sendUpdate()
            }
        }
        session.ensureRelayRoom()
    }

    fun leave() {
        left = true
        val open = link ?: return
        if (connected) open.send(open.hostPeerId, TableMessage.PartyUpdate(app.profile.displayName, leaving = true))
        // Sending encrypts first, so the connection stays open a moment longer.
        retryLater(LEAVE_GRACE_MS) { open.close() }
    }

    private companion object {
        const val LEAVE_GRACE_MS = 500
    }
}

/** The phone's party screen: join, see who is here, and (for the host) pick a game. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PartyScreen(app: WebAppState, invitedTo: String?) {
    val loc = LocalAppLocale.current.code
    fun t(key: String, vararg args: Any?) = GameplayLocalization.party(key, loc, *args)
    val party = app.party
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                t("title"),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() }
            )
            if (party == null || (invitedTo != null && invitedTo != party.code)) {
                // Someone new types their name into an empty field, not over a stand-in.
                var name by remember { mutableStateOf(app.profile.displayName.takeIf { it != "Player" }.orEmpty()) }
                var code by remember(invitedTo) { mutableStateOf(invitedTo.orEmpty()) }
                OutlinedTextField(name, { name = it.take(24) }, label = { Text(t("yourName")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(code, { code = InviteLinkCodec.roomCodeFromInput(it) }, label = { Text(t("tableCode")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(
                    onClick = {
                        app.profile = app.profile.copy(displayName = BotIdentityCatalog.sanitizeHumanName(name, "Player"))
                        WebPrefs.saveProfile(app.profile)
                        app.joinParty(code.trim())
                    },
                    enabled = code.length >= 4 && name.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                ) { Text(t("joinParty")) }
                TextButton(onClick = { app.open(WebScreen.Home) }) { Text(t("cancel")) }
                return@Column
            }

            val state = party.state
            if (state != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.playerNames.forEachIndexed { i, name ->
                        PartyPlayerChip(name, isHost = i == state.hostIndex, isAway = party.isHost && state.playerIds.getOrNull(i)?.isBlank() == true)
                    }
                }
            }
            SelectableText {
                Text(
                    when {
                        party.ended -> if (state == null) party.problem ?: t("partyEnded") else t("partyEnded")
                        !party.connected -> if (state == null) t("connecting") else t("tvReconnecting")
                        state == null -> t("connecting")
                        party.isHost -> t("youAreHost")
                        party.tableFull -> t("tableFull")
                        state.tableRoomCode.isNotEmpty() -> t("openingTable")
                        else -> t("waitingForFormat", state.hostName.orEmpty())
                    },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            if (!party.ended && state != null) {
                if (party.isHost) {
                    Button(onClick = { app.open(WebScreen.Browse) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(t("chooseGame")) }
                } else if (state.tableRoomCode.isNotEmpty()) {
                    OutlinedButton(onClick = { party.joinTable() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t("goToTable")) }
                }
                SelectableText {
                    Text(t("tvPrivacy"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            TextButton(onClick = { app.leaveParty() }) { Text(t("leaveParty")) }
        }
    }
}

/** On the Join screen: turn this browser into the TV. */
@Composable
fun UseAsTvCard(app: WebAppState) {
    val loc = LocalAppLocale.current.code
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(GameplayLocalization.party("title", loc), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            SelectableText {
                Text(GameplayLocalization.party("useAsTvHelp", loc), style = MaterialTheme.typography.bodyMedium)
            }
            OutlinedButton(onClick = { app.open(WebScreen.Tv()) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(GameplayLocalization.party("useAsTv", loc)) }
        }
    }
}

// ---- This browser as the TV -----------------------------------------------------------------

/** Runs [TvParty] over two relay connections: the party room it opens, and the table it watches. */
private class BrowserTv(onChange: () -> Unit) : TvPartyLink {
    /** A key of its own, so a phone sharing this browser's profile is never mistaken for the TV. */
    private val profile = Ed25519.createProfile("TV")
    val party = TvParty(this, onChange)
    private var room: RelayLink? = null
    private var claim: RelayLink.RoomClaim? = null
    private var reclaims = 0
    private var table: RelayLink? = null

    override fun openRoom() {
        room?.close()
        val link = RelayLink(WebPrefs.relayUrl, profile, object : LinkListener {
            override fun onPeerConnected(link: PeerLink, peerId: String) = Unit
            override fun onPeerDisconnected(link: PeerLink, peerId: String) {
                if (link === room) party.onPhoneDisconnected(peerId, Browser.nowMs())
            }
            override fun onMessage(link: PeerLink, peerId: String, message: TableMessage) {
                if (link === room) party.onPhoneMessage(peerId, message, Browser.nowMs())
            }
        })
        room = link
        link.host(maxPeers = 32, onRoom = {
            claim = link.claim
            reclaims = 0
            party.onRoomOpen(it, Browser.nowMs())
        }, onError = { err ->
            if (room !== link || link.isOpen) return@host
            if (RelayLink.isRoomGone(err) || ++reclaims > MAX_RECLAIMS) claim = null
            party.onRoomFailed(err, Browser.nowMs())
        }, reclaim = claim)
    }

    override fun send(peerId: String, message: TableMessage) {
        room?.send(peerId, message)
    }

    override fun watchTable(roomCode: String) {
        table?.close()
        val link = RelayLink(WebPrefs.relayUrl, profile, object : LinkListener {
            override fun onPeerConnected(link: PeerLink, peerId: String) {
                if (link === table) party.greetings(roomCode, profile.publicKeyHex, profile.displayName).forEach { link.send(peerId, it) }
            }
            override fun onPeerDisconnected(link: PeerLink, peerId: String) {
                if (link === table) party.onTableHostLost()
            }
            override fun onMessage(link: PeerLink, peerId: String, message: TableMessage) {
                if (link === table) party.onTableMessage(message)
            }
        })
        table = link
        link.join(roomCode, onJoined = {}, onError = { err ->
            if (table === link && !link.isOpen) party.onTableFailed(err, Browser.nowMs())
        })
    }

    override fun stopWatching() {
        table?.close()
        table = null
    }

    fun close() {
        stopWatching()
        room?.close()
        room = null
    }

    private companion object {
        const val MAX_RECLAIMS = 5
    }
}

@Composable
fun TvModeScreen(app: WebAppState, tableCode: String?) {
    var state by remember { mutableStateOf<TvScreenState?>(null) }
    val tv = remember(tableCode) {
        lateinit var made: BrowserTv
        made = BrowserTv { state = TvScreenState.of(made.party) }
        made
    }
    DisposableEffect(tv) {
        if (tableCode != null) tv.party.showTable(tableCode) else tv.party.start()
        onDispose { tv.close() }
    }
    LaunchedEffect(tv) {
        while (true) {
            delay(1000)
            tv.party.tick(Browser.nowMs())
        }
    }
    val shown = state ?: TvScreenState.of(tv.party)
    LaunchedEffect(shown.players.isNotEmpty()) { app.tvHasPlayers = shown.players.isNotEmpty() }
    DisposableEffect(Unit) { onDispose { app.tvHasPlayers = false } }
    TvScreen(
        state = shown,
        joinUrl = { "${Browser.siteBase()}#party=$it" },
        siteLabel = Browser.siteBase().substringAfter("://").trimEnd('/'),
        skin = app.skin,
        onShowTable = { code -> app.askToEndParty { app.open(WebScreen.Tv(code)) } },
        onFullScreen = if (Browser.canGoFullScreen()) ({ Browser.toggleFullScreen() }) else null,
        onExit = { app.askToEndParty { app.open(WebScreen.Home) } },
        askingToEnd = app.confirmEndParty,
        onEndParty = { app.leaveAnyway() },
        onKeepParty = { app.stay() }
    )
}
