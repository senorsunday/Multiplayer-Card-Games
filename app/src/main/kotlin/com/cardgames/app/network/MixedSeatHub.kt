package com.cardgames.app.network

import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayTempo
import com.cardgames.core.multiplayer.ClientPlatform
import com.cardgames.core.multiplayer.ConnectionCadence
import com.cardgames.core.multiplayer.ConnectionEvent
import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.multiplayer.ConnectionSwitchCoordinator

/**
 * The Android Hub's view of a table where each human Player has their own Seat Connection
 * (see GLOSSARY.md, "Seat Connection"). It wraps the shared [ConnectionSwitchCoordinator] for
 * Connection Switches and Safe Points, and tracks which device speaks for each remote Seat.
 *
 * Seat 0 is the Hub's own Player and always plays on this screen.
 */
class MixedSeatHub(
    initial: Map<Int, ConnectionKind>,
    val tempo: PlayTempo
) {
    /**
     * Read and changed from transport threads (greetings arrive on each link's reader) and the UI, so
     * every function here runs under this object's lock: picking a waiting Seat and taking it is one step.
     */
    val switcher = ConnectionSwitchCoordinator(initial, tempo)

    @Synchronized
    fun pendingSwitchFor(seat: Int): ConnectionKind? = switcher.pendingSwitchFor(seat)

    /** The match this Hub was created for; another match on screen doesn't use these Seat Connections. */
    var matchId: String? = null

    /** Seat -> key of the device that took it (live peer id, or the signer of its turn codes). */
    private val seatOwner = linkedMapOf<Int, String>()

    /**
     * Live Seats no device has joined yet. They are held: the table waits at their turn and the Turn
     * Timer doesn't run, unless the Hub lets an AI hold the Seat meanwhile.
     */
    private val awaiting = initial.filterValues { it.cadence == ConnectionCadence.LIVE }.keys.toMutableSet()

    /** Wi-Fi Browser Host Seats a browser Player has joined. Browsers carry no key, so no owner is recorded. */
    private val browserJoined = mutableSetOf<Int>()

    /**
     * Browser Seats whose Player lost their place when the Browser Host stopped. The table PIN still
     * lets a browser take them, but a switch to another connection keeps them for their Player.
     */
    private val browserLeft = mutableSetOf<Int>()

    /**
     * Seats whose browser Player switched them to another connection. Nobody's key is known to bind
     * them to, so nobody takes them until the Hub lets someone else take the Seat ([releaseSeat]).
     */
    private val heldForItsPlayer = mutableSetOf<Int>()

    @Synchronized
    fun isHeldForItsPlayer(seat: Int): Boolean = seat in heldForItsPlayer

    /** Seats that still have a Player the Hub could let someone else replace. */
    @Synchronized
    fun releasableSeats(): Set<Int> =
        awaiting.filterTo(linkedSetOf()) { seatOwner[it] != null } + heldForItsPlayer

    @Synchronized
    fun connections(): Map<Int, ConnectionKind> = switcher.currentConnections()

    @Synchronized
    fun connectionOf(seat: Int): ConnectionKind? = switcher.connectionOf(seat)

    @Synchronized
    fun localSeats(): Set<Int> = connections().filterValues { it.isLocal }.keys

    @Synchronized
    fun isTurnCodeSeat(seat: Int): Boolean = connectionOf(seat)?.cadence == ConnectionCadence.TURN_BY_TURN

    @Synchronized
    fun turnCodeSeats(): Set<Int> = connections().filterValues { it.cadence == ConnectionCadence.TURN_BY_TURN }.keys

    @Synchronized
    fun awaitingSeats(): Set<Int> = awaiting.toSet()

    @Synchronized
    fun ownerOf(seat: Int): String? = seatOwner[seat]

    @Synchronized
    fun seatOwnedBy(peerId: String): Int? = seatOwner.entries.firstOrNull { it.value == peerId }?.key

    /** Every live transport this table needs running on the Hub. */
    @Synchronized
    fun requiredTransports(): Set<TransportChannelKind> =
        connections().values.mapNotNullTo(linkedSetOf()) { liveTransportFor(it) }

    /**
     * Seats a device that joined on [transport] as [peerId]: its old Seat if it had one, else the
     * first Seat still waiting on that transport. Returns null if no Seat fits.
     */
    @Synchronized
    fun bindLivePeer(
        peerId: String,
        transport: TransportChannelKind?,
        preferredSeat: Int? = null,
        /** False binds only [preferredSeat]: a claim that doesn't fit takes no other Seat. */
        fallback: Boolean = true
    ): Int? {
        seatOwnedBy(peerId)?.let { seat ->
            if (transport == null || liveTransportFor(connectionOf(seat)) == transport) {
                awaiting -= seat
                return seat
            }
            // Already seated over another connection: one device holds one Seat. A switch releases
            // the old binding first.
            return null
        }
        fun fits(s: Int): Boolean {
            val kind = connectionOf(s)
            // A Seat that has a Player waits for that Player; only the Hub hands it to someone else.
            return seatOwner[s] == null && s !in heldForItsPlayer && kind != ConnectionKind.WIFI_BROWSER_HOST &&
                (transport == null || liveTransportFor(kind) == transport)
        }
        // A Seat the Player claimed in the lobby comes first, if it is waiting on their connection.
        val seat = preferredSeat?.takeIf { it in awaiting && fits(it) }
            ?: (if (fallback) awaiting.sorted().firstOrNull { fits(it) } else null)
            ?: return null
        awaiting -= seat
        seatOwner[seat] = peerId
        return seat
    }

    /** A browser Player registered for [seat] through the Wi-Fi Browser Host; the Seat stops waiting. */
    @Synchronized
    fun markBrowserJoined(seat: Int): Boolean {
        if (connectionOf(seat) != ConnectionKind.WIFI_BROWSER_HOST || seat in heldForItsPlayer) return false
        browserJoined += seat
        browserLeft -= seat
        return awaiting.remove(seat)
    }

    /**
     * The Browser Host stopped, so every browser Player lost their place: their Seats wait again
     * (and the Hub may let an AI hold them). Returns whether any Seat changed.
     */
    @Synchronized
    fun markBrowserSeatsWaiting(): Boolean {
        val browserSeats = connections().filterValues { it == ConnectionKind.WIFI_BROWSER_HOST }.keys
        browserLeft += browserSeats.filter { it in browserJoined }
        browserJoined -= browserSeats
        return awaiting.addAll(browserSeats)
    }

    /** Replaces [seat]'s key [oldPeerId] with [newPeerId], after the Hub's Player approved it. */
    @Synchronized
    fun rebindSeatOwner(seat: Int, oldPeerId: String, newPeerId: String): Boolean {
        if (seatOwner[seat] != oldPeerId || seatOwnedBy(newPeerId) != null) return false
        seatOwner[seat] = newPeerId
        return true
    }

    /**
     * The Hub's Player lets someone else take [seat]: it forgets the Seat's Player, so the next device
     * (or browser) that joins on its connection takes it. Only a live Seat still waiting for its Player
     * can be released. Returns the key it forgot, or null if nothing changed.
     */
    @Synchronized
    fun releaseSeat(seat: Int): String? {
        if (seat == HUB_SEAT) return null
        // A former browser Player's Seat has no key to forget: "" says it was released all the same.
        if (heldForItsPlayer.remove(seat)) return seatOwner.remove(seat) ?: ""
        if (seat !in awaiting) return null
        return seatOwner.remove(seat)
    }

    /**
     * A Seat kept for its browser Player came back to the Wi-Fi Browser Host with that Player's token:
     * it is theirs again, as before the switch.
     */
    @Synchronized
    fun returnToItsBrowserPlayer(seat: Int) {
        if (connectionOf(seat) != ConnectionKind.WIFI_BROWSER_HOST || !heldForItsPlayer.remove(seat)) return
        browserJoined += seat
        awaiting -= seat
    }

    /**
     * A Seat kept for its browser Player came back to the Wi-Fi Browser Host, but that Player's token
     * was lost when the Browser Host stopped. It waits like any Seat a stopped Browser Host emptied:
     * the table PIN lets a browser take it again.
     */
    @Synchronized
    fun reopenToBrowserPin(seat: Int) {
        if (connectionOf(seat) != ConnectionKind.WIFI_BROWSER_HOST || !heldForItsPlayer.remove(seat)) return
        browserLeft += seat
        awaiting += seat
    }

    /**
     * Ties a turn-code Seat to the key that signed its first reply (trust on first use). Later replies
     * must come from the same key. Returns false if another key already owns the Seat.
     */
    @Synchronized
    fun bindTurnCodeSigner(seat: Int, signerPeerId: String): Boolean {
        if (seat in heldForItsPlayer) return false
        val known = seatOwner[seat]
        if (known != null && known != signerPeerId) return false
        seatOwner[seat] = signerPeerId
        return true
    }

    @Synchronized
    fun requestSwitch(seat: Int, to: ConnectionKind, atSafePoint: Boolean, nowMs: Long): ConnectionEvent {
        if (seat == HUB_SEAT) return ConnectionEvent.SwitchRefused(seat, com.cardgames.core.multiplayer.ConnectionRefusal.UNKNOWN_SEAT)
        if (ClientPlatform.ANDROID !in to.platforms) {
            return ConnectionEvent.SwitchRefused(seat, com.cardgames.core.multiplayer.ConnectionRefusal.NOT_ALLOWED_FOR_TEMPO)
        }
        return switcher.requestSwitch(seat, to, atSafePoint, nowMs).also { if (it is ConnectionEvent.SwitchApplied) onApplied(it) }
    }

    @Synchronized
    fun onSafePoint(seat: Int, nowMs: Long): ConnectionEvent? =
        switcher.onSafePoint(seat, nowMs)?.also { if (it is ConnectionEvent.SwitchApplied) onApplied(it) }

    @Synchronized
    fun onDealBoundary(nowMs: Long): List<ConnectionEvent> =
        switcher.onDealBoundary(nowMs).onEach { if (it is ConnectionEvent.SwitchApplied) onApplied(it) }

    /**
     * A live target waits for its device. The Seat keeps its Player across the switch: only the same
     * key takes it on the new connection ([bindLivePeer], [bindTurnCodeSigner]), and giving it to
     * someone else goes through [rebindSeatOwner] after the Hub's Player approves.
     */
    @Synchronized
    private fun onApplied(ev: ConnectionEvent.SwitchApplied) {
        // A browser Player leaving the Browser Host keeps their Seat, but there is no key to keep it
        // by: it waits for the Hub to hand it on instead of going to whoever joins first.
        if (ev.from == ConnectionKind.WIFI_BROWSER_HOST) {
            val hadPlayer = browserJoined.remove(ev.seatIndex) or browserLeft.remove(ev.seatIndex)
            if (hadPlayer && seatOwner[ev.seatIndex] == null) heldForItsPlayer += ev.seatIndex
        }
        if (ev.to.cadence == ConnectionCadence.LIVE) {
            awaiting += ev.seatIndex
        } else {
            awaiting -= ev.seatIndex
        }
    }

    /** A short status line for the Seat Connections list. */
    @Synchronized
    fun statusOf(seat: Int, botHeld: Boolean, connectedPeers: Set<String>): String {
        val kind = connectionOf(seat) ?: return "AI"
        val owner = seatOwner[seat]
        return when {
            seat == HUB_SEAT -> "This device"
            kind.isLocal -> "On this screen"
            seat in heldForItsPlayer -> "Kept for its Player until you hand it on"
            seat in awaiting -> if (botHeld) "Not joined yet (AI holds the Seat)" else "Not joined yet"
            kind.cadence == ConnectionCadence.TURN_BY_TURN -> if (owner != null) "Plays by turn code" else "Waiting for first turn code"
            kind == ConnectionKind.WIFI_BROWSER_HOST -> if (botHeld) "AI holds the Seat" else "Browser guest"
            botHeld -> "Dropped (AI holds the Seat)"
            owner != null && owner !in connectedPeers -> "Reconnecting…"
            else -> "Connected"
        }
    }

    /** Placeholder peer id a Seat carries until a device takes it. */
    @Synchronized
    fun placeholderPeerId(seat: Int): String = when {
        connectionOf(seat)?.isLocal == true -> "local-human-$seat"
        connectionOf(seat) == ConnectionKind.WIFI_BROWSER_HOST -> "web-seat-$seat"
        isTurnCodeSeat(seat) -> "turn-seat-$seat"
        else -> "awaiting-seat-$seat"
    }

    companion object {
        const val HUB_SEAT = 0

        /** The Hub-side transport a Live Seat Connection needs, or null for Local and turn-code Seats. */
        fun liveTransportFor(kind: ConnectionKind?): TransportChannelKind? = when (kind) {
            ConnectionKind.SAME_WIFI -> TransportChannelKind.LOCAL_LAN
            ConnectionKind.NEARBY -> TransportChannelKind.OFFLINE_NEARBY
            ConnectionKind.USB_CABLE -> TransportChannelKind.USB_DIRECT
            ConnectionKind.RELAY_ROOM_CODE -> TransportChannelKind.INTERNET_WEBRTC
            ConnectionKind.WIFI_BROWSER_HOST -> TransportChannelKind.LOCAL_WEB_HOST
            else -> null
        }

        /**
         * The Hub's own Seat plays on this screen: Pass-and-Play in turn-based games, and a live
         * on-screen Seat (Split Table kind) in Real-Time and Simultaneous games, where Pass-and-Play
         * isn't allowed.
         */
        fun hubSeatKind(tempo: PlayTempo): ConnectionKind =
            if (tempo == PlayTempo.TURN_BASED) ConnectionKind.PASS_AND_PLAY else ConnectionKind.SPLIT_TABLE

        /** Connections an Android Hub can offer a Seat for a game of [tempo]. */
        fun androidChoices(tempo: PlayTempo): List<ConnectionKind> =
            // A per-Seat Direct invite has no offer/reply flow on a mixed table yet (it would quietly
            // open a relay room), so it isn't offered here.
            ConnectionKind.availableOn(ClientPlatform.ANDROID, tempo).filter { it != ConnectionKind.DIRECT_INVITE }

        /** True when the per-seat table differs from what one table-wide play mode can express. */
        fun isMixed(connections: Map<Int, ConnectionKind>): Boolean =
            connections.filterKeys { it != HUB_SEAT }.values.toSet().let { kinds ->
                kinds.size > 1 || kinds.any { !it.isLocal }
            }

        /**
         * The engine play mode for a mixed table: Pass-and-Play keeps handoffs between the Seats on
         * this screen (the controller's screen Seats), and a single Local kind keeps its own mode.
         */
        fun controllerPlayMode(connections: Map<Int, ConnectionKind>): PlayMode {
            val local = connections.values.filter { it.isLocal }
            return when {
                local.isNotEmpty() && local.all { it == ConnectionKind.SPLIT_TABLE } && connections.values.all { it.isLocal } -> PlayMode.SPLIT_TABLE
                connections.size >= 2 -> PlayMode.PASS_AND_PLAY
                else -> PlayMode.SOLO_AI
            }
        }
    }
}
