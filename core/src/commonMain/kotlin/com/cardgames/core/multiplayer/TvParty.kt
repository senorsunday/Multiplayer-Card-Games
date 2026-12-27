package com.cardgames.core.multiplayer

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.model.BotIdentityCatalog
import com.cardgames.core.model.PlayMode
import com.cardgames.core.platform.currentTimeMillis
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.table.ShownCallout
import com.cardgames.core.table.TableCallouts

/** The connections a TV needs, supplied by the browser and Android TV builds. */
interface TvPartyLink {
    /** Opens the party room, or takes it back after a drop. Answers with [TvParty.onRoomOpen] or [TvParty.onRoomFailed]. */
    fun openRoom()

    fun send(peerId: String, message: TableMessage)

    /** Joins the table in [roomCode] as a Spectator, replacing any table watched before. */
    fun watchTable(roomCode: String)

    fun stopWatching()
}

/**
 * The TV's side of party mode (docs/adr/0004). The TV opens a party room where phones meet, shows
 * whatever table the host's phone opens, and never takes a Seat or holds anyone's cards.
 *
 * The first phone to join is the host. Its device is the Hub of every table it opens, so nothing about
 * hosting changes during a Match. If the host leaves or stays away, the next phone in join order is host.
 *
 * With [showTable] the TV instead shows one table that is already open, without a party room.
 *
 * Not thread-safe: call it from one thread.
 */
class TvParty(private val link: TvPartyLink, private val onChange: () -> Unit) {
    data class Player(val peerId: String, val name: String, val awaySinceMs: Long? = null) {
        val isAway: Boolean get() = awaySinceMs != null
    }

    var partyCode: String? = null
        private set
    /** Everyone in the party, in join order: the first is the host. */
    var players: List<Player> = emptyList()
        private set
    /** Room code of the table on show, or null between games. */
    var tableCode: String? = null
        private set
    var presetId: String = ""
        private set
    /** The table as a Spectator sees it, once its Hub has sent a view. */
    var table: TableMatchController? = null
        private set
    private var allCallouts = TableCallouts()
    /** What Players at the table on show have just called out. */
    val callouts: List<ShownCallout> get() = table?.let { allCallouts.at(it.matchId) }.orEmpty()
    /** False while the connection to the table's Hub is down; [table] then shows the last view. */
    var tableConnected: Boolean = false
        private set
    /** Why the party room can't be reached, until it can. */
    var roomProblem: String? = null
        private set
    /** Why the table can't be reached, until it can. */
    var tableProblem: String? = null
        private set

    val host: Player? get() = players.firstOrNull()

    private var roomRetryAtMs: Long? = null
    private var tableRetryAtMs: Long? = null
    private var lastSentMs = 0L

    /** Opens a party room for phones to join. */
    fun start() {
        link.openRoom()
    }

    /** Shows the table in [roomCode], which someone has already opened. */
    fun showTable(roomCode: String) {
        val code = cleanCode(roomCode) ?: return
        setTable(code, "")
        onChange()
    }

    // ---- Party room -------------------------------------------------------------------------

    fun onRoomOpen(code: String, nowMs: Long) {
        partyCode = code
        roomProblem = null
        roomRetryAtMs = null
        // Phones couldn't reach the TV while it was cut off: their time away counts from now.
        players = players.map { if (it.isAway) it.copy(awaySinceMs = nowMs) else it }
        onChange()
    }

    fun onRoomFailed(reason: String, nowMs: Long) {
        roomProblem = reason
        roomRetryAtMs = nowMs + RETRY_MS
        for (p in players) markAway(p.peerId, nowMs)
        onChange()
    }

    fun onPhoneMessage(peerId: String, message: TableMessage, nowMs: Long) {
        if (message is TableMessage.PeerHello) {
            // It typed the party's code where a table's code goes. Say what this room is.
            link.send(peerId, TableMessage.PartyState(players.map { it.name }, if (players.isEmpty()) -1 else 0, yourIndex = -1))
            return
        }
        if (message !is TableMessage.PartyUpdate) return
        if (message.leaving) {
            remove(peerId)
        } else {
            val known = players.any { it.peerId == peerId }
            if (!known && players.size >= MAX_PLAYERS) return
            val name = BotIdentityCatalog.sanitizeHumanName(message.displayName.take(24), "Player ${players.size + 1}")
            players = if (known) players.map { if (it.peerId == peerId) Player(peerId, name) else it }
            else players + Player(peerId, name)
            // Only the host opens tables. Another phone's claim is ignored, not an error: it may have been
            // host until a moment ago.
            if (peerId == host?.peerId) setTable(cleanCode(message.tableRoomCode), message.presetId.take(64))
        }
        broadcast(nowMs)
        onChange()
    }

    fun onPhoneDisconnected(peerId: String, nowMs: Long) {
        if (players.none { it.peerId == peerId }) return
        markAway(peerId, nowMs)
        broadcast(nowMs)
        onChange()
    }

    private fun markAway(peerId: String, nowMs: Long) {
        players = players.map { if (it.peerId == peerId && !it.isAway) it.copy(awaySinceMs = nowMs) else it }
    }

    private fun remove(peerId: String) {
        val wasHost = peerId == host?.peerId
        players = players.filter { it.peerId != peerId }
        // The host's phone was the table's Hub, so its table went with it.
        if (wasHost) {
            // Prefer a phone that is here over one that has dropped out.
            players.indexOfFirst { !it.isAway }.takeIf { it > 0 }?.let { i ->
                players = listOf(players[i]) + players.filterIndexed { at, _ -> at != i }
            }
            setTable(null, "")
        }
    }

    private fun broadcast(nowMs: Long) {
        lastSentMs = nowMs
        val names = players.map { it.name }
        val ids = players.map { if (it.isAway) "" else it.peerId }
        players.forEachIndexed { i, p ->
            if (!p.isAway) link.send(
                p.peerId,
                TableMessage.PartyState(
                    names, hostIndex = 0, yourIndex = i, tableRoomCode = tableCode.orEmpty(), presetId = presetId,
                    playerIds = if (i == 0) ids else emptyList()
                )
            )
        }
    }

    // ---- The table on show ------------------------------------------------------------------

    private fun setTable(code: String?, preset: String) {
        presetId = if (code == null) "" else preset
        if (code == tableCode) return
        tableCode = code
        table = null
        tableConnected = false
        tableRetryAtMs = null
        tableProblem = null
        if (code == null) link.stopWatching() else link.watchTable(code)
    }

    /**
     * What to send the table's Hub on reaching it, first time or not: who this is, and, if a table is
     * already on show, a request for its current view. An app Hub only sends one unasked after a move.
     */
    fun greetings(roomCode: String, tvPeerId: String, tvName: String): List<TableMessage> = listOfNotNull(
        TableMessage.PeerHello(
            roomCode, tvPeerId, tvName, isSpectator = true,
            // A TV never votes or hosts, and it stays with a table that moves to another Hub.
            signsBallots = false, isBrowserGuest = true
        ),
        table?.let { TableMessage.ResyncRequest(it.matchId, tvPeerId, tvName) }
    )

    fun onTableMessage(message: TableMessage) {
        when (message) {
            is TableMessage.SeatView -> {
                // Only a Spectator's view belongs on a screen everyone can see.
                if (tableCode == null || message.seatIndex != SeatViews.SPECTATOR) return
                table = runCatching { SeatViews.guestTable(table, message, PlayMode.WEBRTC_P2P) }.getOrNull() ?: return
                tableConnected = true
                tableProblem = null
                onChange()
            }
            is TableMessage.Callout -> {
                if (message.matchId != table?.matchId) return
                allCallouts = allCallouts.plus(message.matchId, message.seatIndex, message.callout, currentTimeMillis(), gapMs = 0) ?: return
                onChange()
            }
            else -> Unit
        }
    }

    /** The table's Hub dropped out of its room. The link stays open and hears from it when it returns. */
    fun onTableHostLost() {
        if (tableCode == null) return
        tableConnected = false
        onChange()
    }

    /** The TV's own connection to the table failed; it tries again shortly. */
    fun onTableFailed(reason: String, nowMs: Long) {
        if (tableCode == null) return
        tableConnected = false
        tableProblem = reason
        tableRetryAtMs = nowMs + RETRY_MS
        onChange()
    }

    // ---- Time -------------------------------------------------------------------------------

    /** Call about once a second. */
    fun tick(nowMs: Long) {
        roomRetryAtMs?.takeIf { nowMs >= it }?.let {
            roomRetryAtMs = null
            link.openRoom()
        }
        tableRetryAtMs?.takeIf { nowMs >= it }?.let {
            tableRetryAtMs = null
            tableCode?.let(link::watchTable)
        }
        // While the TV itself is cut off it can't tell who has left, so nobody loses their place.
        if (roomProblem != null) return
        val gone = players.filter { p ->
            val away = p.awaySinceMs ?: return@filter false
            val limit = if (p.peerId == host?.peerId && tableCode == null) HOST_AWAY_MS else PLAYER_AWAY_MS
            nowMs - away >= limit
        }
        if (gone.isNotEmpty()) {
            gone.forEach { remove(it.peerId) }
            broadcast(nowMs)
            onChange()
        } else if (nowMs - lastSentMs >= KEEP_ALIVE_MS && players.any { !it.isAway }) {
            // The relay closes a room that carries no messages for an hour.
            broadcast(nowMs)
        }
    }

    private fun cleanCode(raw: String): String? =
        raw.trim().uppercase().takeIf { it.length in 4..16 && it.all { c -> c in 'A'..'Z' || c in '0'..'9' } }

    companion object {
        /** The party room's size on the relay is 32, and the TV is in it. */
        const val MAX_PLAYERS = 31
        const val RETRY_MS = 4_000L
        /** How long the host may be away between games before the next phone takes over. */
        const val HOST_AWAY_MS = 20_000L
        /** How long anyone else, or a host with a table open, may be away. */
        const val PLAYER_AWAY_MS = 120_000L
        const val KEEP_ALIVE_MS = 10 * 60_000L
    }
}
