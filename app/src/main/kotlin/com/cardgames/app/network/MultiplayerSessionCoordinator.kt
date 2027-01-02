package com.cardgames.app.network

import com.cardgames.core.catalog.FamilyRegistry
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.multiplayer.HubHandover
import com.cardgames.core.protocol.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.security.SecureRandom
import java.util.UUID

enum class TransportChannelKind(val label: String) {
    INTERNET_WEBRTC("Internet P2P (Encrypted Relay)"),
    LOCAL_LAN("Same Wi-Fi (LAN)"),
    OFFLINE_NEARBY("Offline Proximity (Nearby)"),
    USB_DIRECT("Direct USB Cable"),
    LOCAL_WEB_HOST("Local Wi-Fi Browser Host"),
    SMS_MMS_RCS("SMS / Messenger Turn Sync"),
    ULTRASONIC_AUDIO("Ultrasonic / Phone-Call Modem"),
    BLUETOOTH("Bluetooth")
}


data class MultiplayerRoomState(
    val isActive: Boolean = false,
    val isHost: Boolean = false,
    val isSpectator: Boolean = false,
    val hostPeerId: String = "",
    val hostTerm: Int = 0,
    val roomCode: String = "",
    val transportKind: TransportChannelKind = TransportChannelKind.INTERNET_WEBRTC,
    val fairPlayMode: FairPlayMode = FairPlayMode.PRIVATE_SHUFFLING,
    val connectedPeers: Map<String, String> = emptyMap(), // peerId -> displayName (seated human players)
    val spectators: List<Spectator> = emptyList(),
    val readyPeers: Set<String> = emptySet(),
    val claimedSeats: Map<Int, String> = emptyMap(), // seatIndex -> peerId
    /** Players whose app can't sign house-rule ballots, so they can play but not propose or vote. */
    val peersWithoutBallots: Set<String> = emptySet(),
    /** Players in a browser, who can't take over as Host. */
    val browserPeers: Set<String> = emptySet(),
    /** Devices that greeted this one through the app or a room link, so they can follow a Match to a new Hub. */
    val greetedPeers: Set<String> = emptySet(),
    val disconnectedPeerIds: Set<String> = emptySet(),
    /** This device's own link to the relay. Only a room with a room code over the internet has one. */
    val link: RelayLinkState = RelayLinkState.UP,
    val botHeldSeats: Set<Int> = emptySet(),
    val activeRuleProposals: List<ActiveRuleProposal> = emptyList(),
    val resolvedRuleProposalIds: Set<String> = emptySet(),
    val syncedRulesetCode: String? = null,
    val previewPresetId: String? = null,
    val previewSeatCount: Int? = null,
    val statusMessage: String = "Offline / Local",
    val lastError: String? = null,
    val inviteUri: String? = null
) {
    /** True for a Guest whose Host can't be reached: nothing they do at the table gets there. */
    val hostIsAway: Boolean
        get() = isActive && !isHost &&
            (link != RelayLinkState.UP || (hostPeerId.isNotBlank() && hostPeerId in disconnectedPeerIds))

    /** The first Seat is the Host's. Everyone else may ask for any other. */
    fun canClaimSeat(peerId: String, seatIndex: Int): Boolean =
        seatIndex in (if (peerId == hostPeerId) 0 else 1) until (previewSeatCount ?: 32).coerceIn(2, 32)
}

/**
 * The app's table, as the coordinator needs it to pass a Match in progress to another Hub. The coordinator
 * calls [pack], [becomeHub] and [becomeGuest] under [underTableLocks].
 */
interface TableHandoverPort {
    /** Runs [block] while no move can reach the table. Taken before the coordinator's own locks. */
    fun <T> underTableLocks(block: () -> T): T

    /** Whether the table on this device is one that can move to another Hub. */
    fun canMove(): Boolean

    /** The table for [newHubPeerId], or null if it can't move as it is now. */
    fun pack(newHubPeerId: String): HubHandover.PackedTable?

    /** Rebuilds the table in [message] without showing it. Null if this app can't. */
    fun fingerprintOf(message: TableMessage.TableHandover): String?

    /** Puts the table in [message] on this device, now its Hub. Returns false if this app can't. */
    fun becomeHub(message: TableMessage.TableHandover): Boolean

    /** Keeps only this device's own Seat View of the table it hosted. */
    fun becomeGuest()

    /** Tells the person at this table how the handover went. */
    fun tell(message: String)
}

/**
 * Unified P2P coordinator bridging [CardTableSession] + [WireCodec] with [LanSocketTransport],
 * [NearbyConnectionsTransport], [RemoteRelayTransport], or [InMemoryTransportHub]
 * (Issues #15, #25, #54, #55, #58, #59, #60).
 */
class MultiplayerSessionCoordinator(
    profile: PlayerProfile,
    @Volatile private var transport: PeerTransport? = null,
    var onLobbySynced: (TableMessage.LobbySync) -> Unit = {},
    var onRemoteSeatMove: (matchId: String, seatIndex: Int, encodedAction: String) -> Unit = { _, _, _ -> },
    var onRulesPreviewReceived: (TableMessage.LobbyRulesPreview) -> Unit = {},
    var onResyncRequested: (fromPeerId: String, msg: TableMessage.ResyncRequest) -> Unit = { _, _ -> },
    var onResyncStateReceived: (TableMessage.ResyncState) -> Unit = {},
    /** The Hub's view of this device's Seat (or of the table, for a Spectator): the Guest's table. */
    var onSeatViewReceived: (TableMessage.SeatView) -> Unit = {},
    var onBotTakeoverReceived: (TableMessage.SeatBotTakeover) -> Unit = {},
    /** The Hub has no Seat for this device, or gave its Seat to someone else. */
    var onSeatRefused: () -> Unit = {},
    /** Whether the table on this screen shows an AI on this device's own Seat. */
    var ownSeatShownWithAi: () -> Boolean = { true },
    /** Shows a callout from another Player, and answers false if it was ignored. The Hub passes on only what it shows. */
    var onCalloutReceived: (TableMessage.Callout) -> Boolean = { false },
    var onRuleProposalApproved: (matchId: String, key: String, value: String) -> Unit = { _, _, _ -> },
    var onAutoResyncNeeded: (matchId: String) -> Unit = {},
    var onHostMigrated: (newHostPeerId: String, term: Int) -> Unit = { _, _ -> },
    /** A seated (non-spectator) peer said hello; the Hub of a mixed table may give them a Seat mid-match. */
    var onPeerGreeted: (peerId: String, displayName: String) -> Unit = { _, _ -> },
    /** The table that [transferHostTo] moves mid-match. Without one, only a lobby changes Host. */
    var tableHandover: TableHandoverPort? = null,
    /** The games this device knows, so a Guest can size a Host-Dealt deck itself before auditing it. */
    private val registry: FamilyRegistry = DefaultFamilyRegistry.create()
) {
    /**
     * How long a dropped Player's Seat waits for them before an AI takes it over (the glossary's
     * reconnect grace). Reconnecting inside it cancels the takeover.
     */
    var takeoverGraceMs: Long = DEFAULT_TAKEOVER_GRACE_MS

    /** Runs a task after a delay and returns its cancel; tests swap in their own clock. */
    var scheduleAfter: (delayMs: Long, task: () -> Unit) -> (() -> Unit) = { delayMs, task ->
        val future = takeoverTimer.schedule(task, delayMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        ({ future.cancel(false) })
    }

    private val pendingTakeovers = java.util.concurrent.ConcurrentHashMap<String, () -> Unit>()
    /** The disconnect each pending takeover belongs to; a timer acts only while its own is current. */
    private val takeoverTokens = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /**
     * Held while a disconnect is accepted, while a takeover timer decides and announces, and while a
     * returning Player's greeting clears their disconnect, so none of these can interleave.
     */
    private val takeoverLock = Any()

    /**
     * Runs [block] under the lock a takeover timer decides under, so a Seat the Hub reassigns can't
     * be handed to an AI by a timer that checked its owner just before the reassignment.
     */
    fun <T> withTakeoverLock(block: () -> T): T = synchronized(takeoverLock) { block() }

    /** Stops [peerId]'s pending AI takeover (their Seat moved on, or they came back). */
    fun cancelPendingTakeover(peerId: String) {
        takeoverTokens.remove(peerId)
        pendingTakeovers.remove(peerId)?.invoke()
    }

    /**
     * Whether [peerId] reaches us now as a Player: no drop of theirs on record, not a Spectator. Call it under
     * [withTakeoverLock], so a drop can't be accepted between this answer and acting on it.
     */
    fun reachesAsPlayerNow(peerId: String): Boolean {
        val room = _roomState.value
        return stillReaches(peerId) && peerId !in room.disconnectedPeerIds &&
            room.spectators.none { it.peerId == peerId }
    }

    /** Whether [peerId] still reaches us, on any connection. */
    private fun stillReaches(peerId: String): Boolean {
        val t = transport ?: return false
        return if (t is CompositePeerTransport) t.isRouted(peerId) else peerId in t.connectedPeerIds()
    }

    /**
     * When set, applies a validated remote Seat move and says whether the table accepted it. The Hub
     * forwards only accepted moves to its other connections. [onRemoteSeatMove] still fires afterwards.
     */
    @Volatile
    var acceptRemoteSeatMove: ((matchId: String, seatIndex: Int, encodedAction: String, sequenceNumber: Int) -> Boolean)? = null
    private val seatMoveLock = Any()

    /**
     * Runs [block] while no remote Seat move is being applied, so a table rebuilt from the current
     * one can't lose a move that lands on the old table meanwhile.
     */
    fun <T> withSeatMoveLock(block: () -> T): T = synchronized(seatMoveLock) { block() }

    @Volatile
    var profile: PlayerProfile = profile
        private set

    val localPeerId: String
        get() = profile.publicKeyHex

    private val _roomState = MutableStateFlow(MultiplayerRoomState())
    val roomState: StateFlow<MultiplayerRoomState> = _roomState.asStateFlow()

    private val _safetyCodes = MutableStateFlow<Map<String, String>>(emptyMap())
    /** The safety code for each device with a secure channel to this one, by peer ID ([SafetyCodeSource]). */
    val safetyCodes: StateFlow<Map<String, String>> = _safetyCodes.asStateFlow()
    private val safetyCodesLock = Any()

    /** Reads and publishes as one step, so an older reading can't replace a newer one. */
    private fun refreshSafetyCodes() = synchronized(safetyCodesLock) {
        _safetyCodes.value = (transport as? SafetyCodeSource)?.safetyCodes().orEmpty()
    }

    @Volatile
    var tableSession: CardTableSession? = null
        private set

    @Volatile private var activeMatchId: String? = null
    @Volatile private var activeSeats: List<Seat> = emptyList()
    private val earlyVotes = ArrayList<Pair<String, TableMessage.HouseRuleVote>>()
    /**
     * The handoffs that led from the room's first Host (the one the relay names to newcomers) to the
     * current one, oldest first. A newcomer who can't reach that first Host follows these signatures.
     */
    @Volatile private var handoffChain: List<TableMessage.HostMigration> = emptyList()
    /**
     * Hosts who dropped and were replaced by election, oldest first, on the way to the current Host. Any
     * of them takes the lobby back on return: they never agreed to give it up. Empty for a Host who
     * opened the room or was handed it.
     */
    @Volatile private var replacedHosts: List<String> = emptyList()
    /** An election result this device refused because it still saw the old Host. Used if that Host then drops. */
    @Volatile private var refusedClaim: TableMessage.HostMigration? = null
    /**
     * While this device hosts by election: who signed handoffs show the replaced Host had really chosen, so the
     * election was a mistake (this device missed the handoff during its own outage).
     */
    @Volatile private var provenHost: String? = null
    /** Whether this device has heard from the room's Host at all since joining. */
    @Volatile private var hostEverReached: Boolean = false
    /** Who told this returning Host that the room started a Match under somebody else, by what they said. */
    private val matchWitnesses = HashMap<TableMessage.HostMigration, MutableSet<String>>()
    @Volatile private var lobbyReconnectedAfterOutage: Boolean = false

    /** A table this Hub offered to [peerId], who hasn't taken it yet. */
    private class OfferedTable(val peerId: String, val name: String, val id: String, val fingerprint: String)
    @Volatile private var offeredTable: OfferedTable? = null
    /**
     * The table this device handed to another Hub, by that Hub's peer ID, until its first Seat View shows it
     * arrived. Sent again if that device reconnects first.
     */
    @Volatile private var unconfirmedHandover: Pair<String, TableMessage.TableHandover>? = null
    /** Whether this Guest followed a handover and is waiting for the new Hub's first Seat View. */
    @Volatile private var awaitingNewHub: Boolean = false
    private val localVoteRevisions = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private var moveSeqCounter = 0
    private val roomChars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val rng = SecureRandom()

    init {
        transport?.let { attachTransport(it, _roomState.value.transportKind) }
    }

    /** True while this coordinator is bound to an in-progress Match. */
    fun hasActiveMatch(): Boolean = activeMatchId != null

    /** Updates the active local identity (e.g., rename, key rotation, or full local data wipe). */
    fun updateProfile(newProfile: PlayerProfile, resetSession: Boolean = false) {
        profile = newProfile
        if (resetSession) {
            leaveRoom()
        } else {
            _roomState.update { cur ->
                if (cur.isActive && localPeerId in cur.connectedPeers) {
                    cur.copy(connectedPeers = cur.connectedPeers + (localPeerId to newProfile.displayName))
                } else cur
            }
        }
    }

    /** The transport messages currently go out on (a [CompositePeerTransport] on a mixed table's Hub). */
    fun activeTransport(): PeerTransport? = transport

    fun attachTransport(newTransport: PeerTransport, kind: TransportChannelKind) {
        transport = newTransport
        lostLink = null
        // Construct CardTableSession first, then register our multiplexer listener so both receive every message.
        tableSession = CardTableSession(
            profile = profile,
            transport = newTransport,
            deckSizeFor = { ruleset, seats -> TableMatchController.dealDeckSize(registry, ruleset, seats.size) }
        )
        newTransport.setMessageListener { fromPeerId, msg ->
            if (transport !== newTransport) return@setMessageListener
            handleIncoming(fromPeerId, msg)
        }
        newTransport.setConnectionLifecycleListener(
            onPeerDisconnected = { droppedPeerId ->
                if (transport !== newTransport) return@setConnectionLifecycleListener
                handleTransportPeerDisconnected(droppedPeerId)
            },
            onReconnected = {
                if (transport !== newTransport) return@setConnectionLifecycleListener
                handleTransportReconnected()
            }
        )
        if (newTransport is RemoteRelayTransport) {
            newTransport.setLinkListener { link -> showLink(newTransport, link) }
            newTransport.setRefusalListener { error -> showRefusal(newTransport, error) }
            newTransport.setConnectionListener { peerId, connected ->
                if (transport === newTransport && connected) {
                    val hostWasAway = _roomState.value.let { peerId == it.hostPeerId && it.hostIsAway }
                    if (peerId == _roomState.value.hostPeerId) {
                        hostEverReached = true
                        // A Host greets nobody, so its secure channel coming up is what says it's back.
                        _roomState.update {
                            if (!it.hostIsAway) it
                            else it.copy(disconnectedPeerIds = it.disconnectedPeerIds - peerId, statusMessage = "Reconnected to Room ${it.roomCode}")
                        }
                    }
                    tellAboutHost(peerId)
                    resendUnconfirmedHandover(peerId)
                    if (peerId == _roomState.value.hostPeerId) catchUpWithHost(hostWasAway)
                    // Guests of a Mesh room greet each other too: an election needs everyone to know the
                    // same Players. The Host is greeted when this device joins.
                    val room = _roomState.value
                    if (!newTransport.isStarTopology && room.hostPeerId.isNotBlank() && peerId != room.hostPeerId) {
                        sendPeerHelloNow(peerId)
                    }
                }
            }
        }
        (newTransport as? CompositePeerTransport)?.run {
            setLinkListener { link -> showLink(newTransport, link) }
            setRefusalListener { error -> showRefusal(newTransport, error) }
        }
        (newTransport as? SafetyCodeSource)?.setSafetyCodesListener { refreshSafetyCodes() }
        refreshSafetyCodes()
        _roomState.update { it.copy(transportKind = kind, link = RelayLinkState.UP) }
        (newTransport as? HostLink)?.setLostListener {
            if (transport === newTransport) lostLink = newTransport
            showLink(newTransport, RelayLinkState.LOST)
        }
    }

    /**
     * The Host is within reach (again). During a Match, asks it for the table: what either side sent
     * meanwhile is lost, a move included, and nothing else would send it again. A browser Hub also takes
     * nothing from a Guest who hasn't greeted it since the connection dropped. In the lobby, a greeting
     * after [wasAway] brings the Host's latest choice of game.
     */
    private fun catchUpWithHost(wasAway: Boolean) {
        val matchId = activeMatchId
        val room = _roomState.value
        if (!room.isActive || room.isHost || (matchId == null && !wasAway)) return
        sendPeerHelloNow(room.hostPeerId)
        if (matchId != null) requestResync(matchId)
    }

    /** The connection that is gone for good, which can happen before the room it was made for is joined. */
    @Volatile private var lostLink: PeerTransport? = null

    /** The relay dropped one message, which is no failure of the room or of joining it. */
    private fun showRefusal(of: PeerTransport, error: String) {
        if (transport === of) _roomState.update { if (it.isActive) it.copy(statusMessage = error) else it }
    }

    private fun showLink(of: PeerTransport, link: RelayLinkState) {
        if (transport === of) _roomState.update { if (it.isActive) it.copy(link = link) else it }
    }

    /**
     * Deterministically elects the backup Host when the lobby's Host drops:
     * chooses the lowest [Seat.seatIndex] non-AI human seat with a valid P2P peer ID that is still connected.
     * Falls back to lexicographically lowest connected peer ID only if the seat roster is not yet finalized;
     * a finalized roster with no eligible seat yields no successor.
     */
    fun electBackupHost(
        seats: List<Seat>,
        disconnectedPeerIds: Set<String>,
        oldHostPeerId: String
    ): String? {
        val candidateFromSeats = seats
            .filter {
                !it.isAi &&
                    !it.sittingOut &&
                    it.peerId.isNotBlank() &&
                    !isSeatPlaceholder(it.peerId) &&
                    it.peerId != oldHostPeerId &&
                    it.peerId !in disconnectedPeerIds
            }
            .minByOrNull { it.seatIndex }
            ?.peerId
        if (candidateFromSeats != null) return candidateFromSeats
        // Receivers only accept a migration from an eligible seat, so never elect someone else here.
        if (seats.isNotEmpty()) return null
        return (hostCandidates() + localPeerId.takeIf { it in _roomState.value.connectedPeers })
            .filterNotNull()
            .filter { it != oldHostPeerId && it !in disconnectedPeerIds }
            .minOrNull()
    }

    /**
     * Seat IDs that stand for a Player who isn't a live peer (a browser, turn-code or still-unjoined
     * Seat; see [MixedSeatHub]). They can't take the Hub's authority.
     */
    private fun isSeatPlaceholder(peerId: String): Boolean =
        peerId.startsWith("web-seat-") || peerId.startsWith("turn-seat-") || peerId.startsWith("awaiting-seat-")

    fun hostRoom(
        preset: PresetMetadata,
        ruleset: Ruleset,
        expectedSeatCount: Int,
        transportKind: TransportChannelKind = _roomState.value.transportKind,
        explicitRoomCode: String? = null
    ): String {
        val code = (explicitRoomCode ?: generateRoomCode()).uppercase()
        val fairPlay = preset.fairPlayForSeatCount(expectedSeatCount)
        val shareCode = RulesetCodec.toShareCode(ruleset)
        // A ruleset code too long to round-trip falls back to a room-only invite.
        val fullInvite = runCatching {
            InviteLinkCodec.encode(InviteLinkPayload(roomCode = code, presetId = preset.id, rulesetCode = shareCode))
        }.getOrElse { InviteLinkCodec.encode(InviteLinkPayload(roomCode = code, presetId = preset.id)) }
        val qrSafeInvite = if (fullInvite.encodeToByteArray().size <= QrCodeMatrix.MAX_BYTE_CAPACITY) {
            fullInvite
        } else {
            InviteLinkCodec.encode(InviteLinkPayload(roomCode = code, presetId = preset.id))
        }
        val activeTransport = transport
        activeTransport?.setMessageListener { fromPeerId, msg ->
            if (transport !== activeTransport) return@setMessageListener
            handleIncoming(fromPeerId, msg)
        }
        resetHostAuthority()
        localVoteRevisions.clear()
        val prev = _roomState.value
        val existingPeers = prev.connectedPeers.takeIf { prev.isActive }
            ?: mapOf(localPeerId to profile.displayName)
        val existingSpectators = if (prev.isActive) prev.spectators else emptyList()
        val preservedDisconnected = if (activeMatchId != null) prev.disconnectedPeerIds else emptySet()
        val preservedBotHeld = if (activeMatchId != null) prev.botHeldSeats else emptySet()
        _roomState.value = MultiplayerRoomState(
            isActive = true,
            isHost = true,
            isSpectator = false,
            hostPeerId = localPeerId,
            hostTerm = 0,
            roomCode = code,
            transportKind = transportKind,
            fairPlayMode = fairPlay,
            connectedPeers = existingPeers + (localPeerId to profile.displayName),
            spectators = existingSpectators,
            readyPeers = setOf(localPeerId),
            claimedSeats = mapOf(0 to localPeerId),
            disconnectedPeerIds = preservedDisconnected,
            botHeldSeats = preservedBotHeld,
            syncedRulesetCode = shareCode,
            previewPresetId = preset.id,
            previewSeatCount = expectedSeatCount,
            statusMessage = "Hosting Room $code (${fairPlay.shortBadge}) — Waiting for players",
            inviteUri = qrSafeInvite
        )
        return code
    }

    fun joinRoom(
        roomCode: String,
        hostPeerId: String? = null,
        transportKind: TransportChannelKind = _roomState.value.transportKind,
        asSpectator: Boolean = false,
        sendHello: Boolean = true,
        /** The Host's name where the invite or the list of tables gave one. */
        hostName: String? = null
    ) {
        val clean = roomCode.trim().uppercase()
        resetHostAuthority()
        seatLeftToAi = null
        localVoteRevisions.clear()
        val activeTransport = transport
        activeTransport?.setMessageListener { fromPeerId, msg ->
            if (transport !== activeTransport) return@setMessageListener
            handleIncoming(fromPeerId, msg)
        }
        val prev = _roomState.value
        val effectiveHostPeerId = when {
            !hostPeerId.isNullOrBlank() -> hostPeerId
            prev.isActive && prev.roomCode == clean && prev.hostPeerId.isNotBlank() -> prev.hostPeerId
            else -> ""
        }
        val peers = linkedMapOf<String, String>()
        if (!asSpectator) {
            peers[localPeerId] = profile.displayName
        }
        if (effectiveHostPeerId.isNotBlank() && effectiveHostPeerId != localPeerId) {
            peers[effectiveHostPeerId] = prev.connectedPeers[effectiveHostPeerId]
                ?: BotIdentityCatalog.sanitizeHumanName(hostName.orEmpty(), fallback = UNNAMED_HOST)
        }
        val localSpectators = if (asSpectator) listOf(Spectator(localPeerId, profile.displayName)) else emptyList()
        _roomState.value = MultiplayerRoomState(
            isActive = true,
            isHost = false,
            isSpectator = asSpectator,
            hostPeerId = effectiveHostPeerId,
            hostTerm = 0,
            roomCode = clean,
            transportKind = transportKind,
            connectedPeers = peers,
            // The Host sits in the first Seat, so nobody else can claim it.
            claimedSeats = if (effectiveHostPeerId.isNotBlank()) mapOf(0 to effectiveHostPeerId) else emptyMap(),
            spectators = localSpectators,
            statusMessage = if (asSpectator) {
                "Spectating Room $clean via ${transportKind.label}"
            } else {
                "Connected to Room $clean via ${transportKind.label}"
            }
        )
        lostLink?.let { showLink(it, RelayLinkState.LOST) }
        if (sendHello) {
            sendPeerHelloNow()
        }
    }

    /** Sends [TableMessage.PeerHello] for the active room once a transport link is actually ready. */
    fun sendPeerHelloNow(targetPeerId: String? = null) {
        val cur = _roomState.value
        if (!cur.isActive || cur.isHost || cur.roomCode.isBlank()) return
        val hello = localHello(cur)
        val dest = targetPeerId?.takeIf { it.isNotBlank() } ?: cur.hostPeerId.takeIf { it.isNotBlank() }
        // A Hub that is greeted gives the Seat back until it is asked again.
        if ((dest == null || dest == cur.hostPeerId) && activeMatchId?.let { seatStillLeftToAi(it) } != null) awaitingAi = true
        if (dest != null) {
            transport?.sendToPeer(dest, hello)
        } else {
            transport?.broadcast(hello)
        }
    }

    private fun localHello(room: MultiplayerRoomState) = TableMessage.PeerHello(
        roomCode = room.roomCode,
        peerId = localPeerId,
        displayName = profile.displayName,
        isSpectator = room.isSpectator
    )

    /** Interactive pre-game lobby ready check & optional guest seat claiming (Issue #60). */
    fun setLocalReady(ready: Boolean, claimedSeatIndex: Int = -1) {
        val cur = _roomState.value
        if (!cur.isActive || cur.isSpectator) return
        var acceptedClaim = -1
        _roomState.update { state ->
            val nextReady = if (ready) state.readyPeers + localPeerId else state.readyPeers - localPeerId
            val nextClaimed = state.claimedSeats.toMutableMap().apply {
                val owner = this[claimedSeatIndex]
                if (state.canClaimSeat(localPeerId, claimedSeatIndex) && (owner == null || owner == localPeerId)) {
                    entries.removeAll { it.value == localPeerId }
                    put(claimedSeatIndex, localPeerId)
                    acceptedClaim = claimedSeatIndex
                }
            }
            state.copy(readyPeers = nextReady, claimedSeats = nextClaimed)
        }
        transport?.broadcast(
            TableMessage.PeerReady(
                roomCode = cur.roomCode,
                peerId = localPeerId,
                ready = ready,
                claimedSeatIndex = acceptedClaim
            )
        )
    }

    /** Broadcasts host preset/ruleset changes to pre-game lobby guests or post-match Switch Game flow (#58, #60). */
    fun broadcastRulesPreview(presetId: String, ruleset: Ruleset, seatCount: Int) {
        val cur = _roomState.value
        if (!cur.isActive || !cur.isHost) return
        val code = RulesetCodec.toShareCode(ruleset)
        _roomState.update { it.copy(syncedRulesetCode = code, previewPresetId = presetId, previewSeatCount = seatCount) }
        transport?.broadcast(
            TableMessage.LobbyRulesPreview(
                roomCode = cur.roomCode,
                presetId = presetId,
                rulesetCode = code,
                seatCount = seatCount
            )
        )
    }

    fun broadcastLobbyStart(
        matchId: String,
        preset: PresetMetadata,
        ruleset: Ruleset,
        seats: List<Seat>,
        spectators: List<Spectator> = _roomState.value.spectators
    ) {
        // The deal seed never goes out: Guests and Spectators see the table only through Seat Views.
        setActiveMatchId(matchId)
        activeSeats = seats
        // Keep replacedHosts so any Mesh survivor finishing key exchange after Start
        // still learns of the lobby election before receiving Match Seat Views.
        lobbyReconnectedAfterOutage = false
        refusedClaim = null
        val fairPlay = preset.fairPlayForSeatCount(seats.size)
        val shareCode = RulesetCodec.toShareCode(ruleset)
        val session = tableSession
        if (session != null) {
            session.hostSetupLobby(
                matchId = matchId,
                ruleset = ruleset,
                playTempo = preset.playTempo,
                seats = seats,
                spectators = spectators
            )
        } else {
            transport?.broadcast(
                TableMessage.LobbySync(
                    matchId = matchId,
                    hostPeerId = localPeerId,
                    rulesetCode = shareCode,
                    playTempo = preset.playTempo,
                    fairPlayMode = fairPlay,
                    seats = seats,
                    spectators = spectators
                )
            )
        }
        _roomState.update { it.copy(
            hostPeerId = localPeerId,
            fairPlayMode = fairPlay,
            syncedRulesetCode = shareCode,
            spectators = spectators,
            previewPresetId = preset.id,
            previewSeatCount = seats.size,
            botHeldSeats = emptySet(),
            disconnectedPeerIds = emptySet(),
            statusMessage = "Match synced (${seats.size} seats • ${fairPlay.shortBadge})"
        ) }
    }

    /**
     * Sets the Match this device follows. A ballot opened for another Match, or in the lobby before any
     * Match, closes with it: its votes can't change the new Match's rules. A same-Match resync keeps
     * open ballots. Held early votes stay: each is checked against its proposal's digest, which names
     * the Match, so one for another Match never counts, and one for this Match may still be waiting.
     */
    private fun setActiveMatchId(matchId: String) {
        val previous = activeMatchId
        activeMatchId = matchId
        if (previous == matchId || matchId.isBlank()) return
        _roomState.update { cur ->
            val kept = cur.activeRuleProposals.filter { it.approved != null || it.matchId == matchId }
            if (kept.size == cur.activeRuleProposals.size) cur else cur.copy(activeRuleProposals = kept)
        }
    }

    /** Records active match metadata so mid-match sync-method handoffs can immediately resync peers. */
    fun updateActiveMatchContext(matchId: String, seats: List<Seat>) {
        setActiveMatchId(matchId)
        activeSeats = seats
        // A Guest who joined by room code learns the Host's name here: the Host never greets.
        _roomState.update { state ->
            val name = seats.firstOrNull { !it.isAi && it.peerId == state.hostPeerId }?.displayName
            if (state.isHost || name.isNullOrBlank() || state.hostPeerId !in state.connectedPeers) state
            else state.copy(connectedPeers = state.connectedPeers + (state.hostPeerId to name))
        }
    }

    /**
     * Switches the active live [PeerTransport] mid-match without clearing game state, seats, or
     * room membership. Guests catch up from their next Seat View; no deal state is broadcast.
     */
    fun switchLiveTransport(
        newTransport: PeerTransport,
        kind: TransportChannelKind,
        isHost: Boolean,
        roomCode: String = _roomState.value.roomCode.ifBlank { generateRoomCode() },
        statusMessage: String = "Switched sync to ${kind.label}"
    ) {
        attachTransport(newTransport, kind)
        _roomState.update { cur ->
            cur.copy(
                isActive = true,
                isHost = isHost,
                hostPeerId = if (isHost) localPeerId else cur.hostPeerId,
                roomCode = roomCode,
                transportKind = kind,
                statusMessage = statusMessage,
                lastError = null
            )
        }
    }

    /**
     * Sends a move made on this device to the Hub. The Hub itself sends nothing: its Guests learn
     * every move from their next Seat View, since a raw move (such as cards passed) can name cards
     * that aren't theirs to see.
     *
     * [sequenceNumber] is the table position the move was made from,
     * [com.cardgames.core.multiplayer.RemoteMoveGate.sequenceOf] (Deal and move index), which a browser
     * Hub checks before applying it.
     */
    fun broadcastMove(matchId: String, seatIndex: Int, encodedAction: String, sequenceNumber: Int = ++moveSeqCounter) {
        val cur = _roomState.value
        if (cur.isHost) return
        // Whoever moves is back.
        if (seatLeftToAi != null) leaveSeatToAi(matchId, seatIndex, holding = false)
        val move = TableMessage.SeatMove(
            matchId = matchId,
            sequenceNumber = sequenceNumber,
            seatIndex = seatIndex,
            encodedAction = encodedAction
        )
        val host = cur.hostPeerId
        if (host.isNotBlank() && host != localPeerId) transport?.sendToPeer(host, move) else transport?.broadcast(move)
    }

    /** The Hub sends [view] to the Guest [targetPeerId]. */
    fun sendSeatView(targetPeerId: String, view: TableMessage.SeatView) {
        transport?.sendToPeer(targetPeerId, view)
    }

    /** Sends a callout made on this device: a Guest's to the Hub, the Hub's to everyone. */
    fun sendCallout(callout: TableMessage.Callout) {
        val cur = _roomState.value
        if (!cur.isActive || cur.isSpectator) return
        if (cur.isHost) tellTable(callout, except = localPeerId)
        else if (cur.hostPeerId.isNotBlank()) transport?.sendToPeer(cur.hostPeerId, callout)
    }

    /** The Hub sends [callout] to every other device at the table, Spectators included. */
    private fun tellTable(callout: TableMessage.Callout, except: String) {
        for (peer in connectedPeerIds()) if (peer != except) transport?.sendToPeer(peer, callout)
    }

    private fun handleCallout(fromPeerId: String, msg: TableMessage.Callout) {
        if (msg.matchId != activeMatchId) return
        val cur = _roomState.value
        if (!cur.isHost) {
            // Only the Hub speaks for the other Seats.
            if (fromPeerId == cur.hostPeerId) onCalloutReceived(msg)
            return
        }
        // Whoever sent it speaks for their own Seat, whichever one the message names. Spectators have none.
        val seat = activeSeats.firstOrNull { !it.isAi && it.peerId == fromPeerId } ?: return
        val callout = msg.copy(seatIndex = seat.seatIndex)
        if (onCalloutReceived(callout)) tellTable(callout, except = fromPeerId)
    }

    /** Peers connected right now, as the live transport sees them. */
    fun connectedPeerIds(): Set<String> = transport?.connectedPeerIds().orEmpty()

    /** Proposes a between-deal Drop-In house-rule change and broadcasts it to all peers (Issue #55). */
    fun proposeHouseRule(key: String, value: String): String {
        val proposalId = "prop-${UUID.randomUUID().toString().take(8)}"
        val effectiveMatchId = activeMatchId.orEmpty()
        val msg = TableMessage.HouseRuleProposal(
            proposalId = proposalId,
            key = key,
            value = value,
            proposedByPeerId = localPeerId,
            signatureHex = HouseRuleAuth.signProposal(profile, proposalId, key, value, effectiveMatchId),
            matchId = effectiveMatchId
        )
        registerProposal(msg)
        transport?.broadcast(msg)
        // Auto-vote approve from proposer
        voteHouseRule(proposalId, approve = true)
        return proposalId
    }

    /** Casts a local vote on an active between-deal Drop-In house-rule proposal (Issue #55). */
    fun voteHouseRule(proposalId: String, approve: Boolean) {
        val cur = _roomState.value
        if (cur.isSpectator) return
        val existing = cur.activeRuleProposals.firstOrNull { it.proposalId == proposalId }
        val digestHex = existing?.digestHex?.takeIf { it.isNotBlank() }
            ?: existing?.let {
                HouseRuleAuth.proposalDigestHex(
                    it.matchId.ifBlank { activeMatchId.orEmpty() },
                    it.proposedByPeerId,
                    it.proposalId,
                    it.key,
                    it.value
                )
            }.orEmpty()
        val revision = localVoteRevisions.compute(proposalId) { _, prev -> (prev ?: 0) + 1 } ?: 1
        val voteMsg = TableMessage.HouseRuleVote(
            proposalId = proposalId,
            voterPeerId = localPeerId,
            approve = approve,
            signatureHex = HouseRuleAuth.signVote(profile, proposalId, approve, digestHex, revision),
            proposalDigestHex = digestHex,
            revision = revision
        )
        applyProposalVote(voteMsg, requireMatchingDigest = digestHex.isNotBlank())
        transport?.broadcast(voteMsg)
    }

    /** Requests deterministic state resync from the host after reconnecting mid-game (Issue #59). */
    fun requestResync(matchId: String) {
        val msg = TableMessage.ResyncRequest(
            matchId = matchId,
            peerId = localPeerId,
            displayName = profile.displayName
        )
        // Only the host answers; address it directly so transports that are still finishing the host
        // channel (e.g. a relay key exchange) queue the request instead of dropping a broadcast.
        val cur = _roomState.value
        val host = cur.hostPeerId
        if (!cur.isHost && host.isNotBlank() && host != localPeerId) {
            val asked = seatStillLeftToAi(matchId)
            if (asked != null) awaitingAi = true
            transport?.sendToPeer(host, msg)
            if (asked != null) repeatSeatLeftToAi(asked, host)
        } else {
            transport?.broadcast(msg)
        }
    }

    /** Set while an AI plays this device's own Seat at its Player's wish: until they take it back, move or join again. */
    @Volatile private var seatLeftToAi: TableMessage.SeatBotTakeover? = null
    /** True until the table shows the AI this device asked for, or asked for again after coming back. */
    @Volatile private var awaitingAi = false

    /** [seatLeftToAi], unless the Hub's Player has given the Seat back since, which the table shows. */
    private fun seatStillLeftToAi(matchId: String): TableMessage.SeatBotTakeover? {
        val asked = seatLeftToAi?.takeIf { it.matchId == matchId } ?: return null
        if (awaitingAi || ownSeatShownWithAi()) return asked
        seatLeftToAi = null
        return null
    }

    private fun noteAiShown() {
        if (awaitingAi && seatLeftToAi != null && ownSeatShownWithAi()) awaitingAi = false
    }

    /** A Hub gives a Seat back to whoever returns to it, but this Player may still be away: asks again for the AI. */
    private fun repeatSeatLeftToAi(asked: TableMessage.SeatBotTakeover, host: String) {
        var sent: TableMessage.SeatBotTakeover? = asked
        transport?.sendToPeer(host, asked)
        // Its Player may change their mind on another thread meanwhile: what the Host hears last is what they chose last.
        while (seatLeftToAi !== sent) {
            sent = seatLeftToAi
            transport?.sendToPeer(host, sent ?: asked.copy(botHolding = false))
        }
    }

    /** Lets an AI play this device's own Seat, or takes it back. Only the Hub's table has the AI, so a Guest asks the Hub. */
    fun leaveSeatToAi(matchId: String, seatIndex: Int, holding: Boolean) {
        val asked = TableMessage.SeatBotTakeover(matchId, seatIndex, botHolding = holding)
        awaitingAi = true
        seatLeftToAi = asked.takeIf { holding }
        val room = _roomState.value
        if (room.isHost || room.hostPeerId.isBlank()) broadcastBotTakeover(matchId, seatIndex, holding)
        else transport?.sendToPeer(room.hostPeerId, asked)
    }

    /** Host sends deterministic [TableMessage.ResyncState] to a reconnecting peer (Issue #59). */
    fun sendResyncState(targetPeerId: String, state: TableMessage.ResyncState) {
        transport?.sendToPeer(targetPeerId, state)
    }

    /** Marks a peer as disconnected and optionally notifies the table of temporary bot seat hold (Issue #59). */
    fun markPeerDisconnected(peerId: String, seatIndex: Int? = null, matchId: String? = null) {
        _roomState.update { cur ->
            cur.copy(
                disconnectedPeerIds = cur.disconnectedPeerIds + peerId,
                botHeldSeats = if (seatIndex != null) cur.botHeldSeats + seatIndex else cur.botHeldSeats,
                statusMessage = "${cur.connectedPeers[peerId] ?: "Player"} disconnected — Bot holding seat"
            )
        }
        if (seatIndex != null && matchId != null) {
            broadcastBotTakeover(matchId, seatIndex, botHolding = true)
        }
    }

    /** Broadcasts AFK / disconnect temporary bot takeover status for a seat (Issues #54, #59). */
    fun broadcastBotTakeover(matchId: String, seatIndex: Int, botHolding: Boolean) {
        // An update, not a copy of a read: a drop recorded meanwhile on another thread must survive.
        _roomState.update { cur ->
            cur.copy(botHeldSeats = if (botHolding) cur.botHeldSeats + seatIndex else cur.botHeldSeats - seatIndex)
        }
        transport?.broadcast(
            TableMessage.SeatBotTakeover(
                matchId = matchId,
                seatIndex = seatIndex,
                botHolding = botHolding
            )
        )
    }

    fun reportError(message: String) {
        _roomState.update { it.copy(lastError = message, statusMessage = message) }
    }

    /** Clears a previous attempt's error when a new connection attempt begins. */
    fun clearError() {
        _roomState.update { it.copy(lastError = null) }
    }

    fun leaveRoom() {
        pendingTakeovers.keys.toList().forEach { cancelPendingTakeover(it) }
        tableSession = null
        transport = null
        activeMatchId = null
        activeSeats = emptyList()
        synchronized(earlyVotes) { earlyVotes.clear() }
        resetHostAuthority()
        seatLeftToAi = null
        localVoteRevisions.clear()
        moveSeqCounter = 0
        _roomState.value = MultiplayerRoomState()
        refreshSafetyCodes()
    }

    /**
     * Tears down a failed provisional host room without wiping an active match's context or
     * pending AI seat takeovers (used when an in-match live sync switch fails to start).
     * Restores the caller's prior committed host authority under [takeoverLock] while preserving
     * any live `disconnectedPeerIds` and `botHeldSeats` updates that completed during startup.
     */
    fun abortProvisionalHostRoom(
        errorMessage: String,
        restoreIsHost: Boolean = false,
        restoreHostPeerId: String = "",
        restoreDisconnected: Set<String> = emptySet(),
        restoreBotHeld: Set<Int> = emptySet()
    ) {
        if (activeMatchId == null) {
            leaveRoom()
            reportError(errorMessage)
            return
        }
        synchronized(takeoverLock) {
            tableSession = null
            transport = null
            resetHostAuthority()
            _roomState.update { cur ->
                MultiplayerRoomState(
                    isActive = false,
                    isHost = restoreIsHost,
                    hostPeerId = restoreHostPeerId,
                    disconnectedPeerIds = cur.disconnectedPeerIds + restoreDisconnected,
                    botHeldSeats = cur.botHeldSeats + restoreBotHeld,
                    statusMessage = errorMessage,
                    lastError = errorMessage
                )
            }
            refreshSafetyCodes()
        }
    }

    private fun handleTransportPeerDisconnected(droppedPeerId: String): Unit = synchronized(takeoverLock) {
        val cur = _roomState.value
        if (!cur.isActive || droppedPeerId == localPeerId) return
        // A newer link for this Player may already have greeted us; then this close is old news. So is
        // one for a Player who is back in the room but still exchanging keys.
        if (stillReaches(droppedPeerId) || transport?.confirmDeparture(droppedPeerId) == false) return

        val droppedSeatIndex = activeSeats.firstOrNull { !it.isAi && it.peerId == droppedPeerId }?.seatIndex
        val nextDisc = cur.disconnectedPeerIds + droppedPeerId
        val matchId = activeMatchId

        val wasHost = cur.hostPeerId.isNotBlank() && droppedPeerId == cur.hostPeerId
        if (wasHost && (activeMatchId != null || transport?.guestsReachOnlyHost == true)) {
            // Mid-match only the Hub holds the deal, and on a star connection (a Star relay room, LAN,
            // Nearby, USB) guests reach only the Host, so no Guest can assume Host authority here.
            _roomState.update { it.copy(
                disconnectedPeerIds = it.disconnectedPeerIds + droppedPeerId,
                statusMessage = if (activeMatchId != null) {
                    HOST_AWAY_MID_MATCH
                } else {
                    "The host disconnected. Waiting for them to return."
                }
            ) }
            return
        }
        if (wasHost) {
            val claim = refusedClaim
            if (claim != null && claim.term > cur.hostTerm && claim.newHostPeerId != droppedPeerId && stillReaches(claim.newHostPeerId)) {
                // Somebody was already elected while this device still saw the old Host: follow them
                // instead of electing a second Host.
                _roomState.update { it.copy(disconnectedPeerIds = it.disconnectedPeerIds + droppedPeerId) }
                followNewHost(claim)
                return
            }
            val electedHost = electBackupHost(activeSeats, nextDisc, oldHostPeerId = droppedPeerId)
            if (electedHost == localPeerId) {
                val newTerm = cur.hostTerm + 1
                replacedHosts = (replacedHosts - droppedPeerId + droppedPeerId).takeLast(HostHandoffAuth.MAX_REPLACED_HOSTS)
                handoffChain = emptyList()
                refusedClaim = null
                provenHost = null
                _roomState.update { it.copy(
                    isHost = true,
                    hostPeerId = localPeerId,
                    hostTerm = newTerm,
                    disconnectedPeerIds = it.disconnectedPeerIds + droppedPeerId,
                    readyPeers = it.readyPeers + localPeerId,
                    claimedSeats = seatsUnderNewHost(it.claimedSeats, droppedPeerId, localPeerId, oldHostGone = true),
                    statusMessage = "Host disconnected — You assumed Host authority (Term #$newTerm)"
                ) }
                lobbyReconnectedAfterOutage = false
                tableSession?.followHost(localPeerId, newTerm)
                transport?.broadcast(currentHostClaim())
                onHostMigrated(localPeerId, newTerm)
                return
            }
        }

        val name = cur.connectedPeers[droppedPeerId] ?: "Player"
        if (droppedSeatIndex == null || matchId == null) {
            _roomState.update { it.copy(disconnectedPeerIds = it.disconnectedPeerIds + droppedPeerId, statusMessage = "$name disconnected") }
            return
        }
        // The Seat waits for its Player through the reconnect grace; only then does an AI play it.
        _roomState.update { it.copy(
            disconnectedPeerIds = it.disconnectedPeerIds + droppedPeerId,
            statusMessage = "$name disconnected. Their Seat is held for them for now."
        ) }
        holdSeatForReturn(droppedPeerId, droppedSeatIndex, name, matchId)
    }

    /**
     * Gives [droppedPeerId]'s Seat to an AI once the reconnect grace runs out, unless they're back by then.
     * Runs under [takeoverLock].
     */
    private fun holdSeatForReturn(droppedPeerId: String, droppedSeatIndex: Int, name: String, matchId: String) {
        cancelPendingTakeover(droppedPeerId)
        // This disconnect's own timer: one left over from an earlier drop (already waiting for the
        // lock when it was cancelled) finds a newer handle here and does nothing.
        val token = Any()
        takeoverTokens[droppedPeerId] = token
        pendingTakeovers[droppedPeerId] = scheduleAfter(takeoverGraceMs) {
            synchronized(takeoverLock) {
                if (takeoverTokens[droppedPeerId] !== token) return@scheduleAfter
                takeoverTokens.remove(droppedPeerId)
                pendingTakeovers.remove(droppedPeerId)
                val now = _roomState.value
                if (activeMatchId != matchId || droppedPeerId !in now.disconnectedPeerIds) return@scheduleAfter
                // Only the Hub hands a Seat to an AI. A Guest learns of it from the Hub's Seat Views, so
                // its own timer can't mark a Seat on its mirror that has since gone to someone else.
                if (!now.isHost) return@scheduleAfter
                // The Seat may have moved to another connection or Player meanwhile, or they're back.
                val stillTheirs = activeSeats.any { it.seatIndex == droppedSeatIndex && !it.isAi && it.peerId == droppedPeerId }
                // A Player who came back as a Spectator left their Seat: the AI still takes it.
                val returnedAsPlayer = stillReaches(droppedPeerId) && now.spectators.none { it.peerId == droppedPeerId }
                if (!stillTheirs || returnedAsPlayer) return@scheduleAfter
                _roomState.update { it.copy(
                    botHeldSeats = it.botHeldSeats + droppedSeatIndex,
                    statusMessage = "$name hasn't come back. An AI is holding their Seat."
                ) }
                val takeover = TableMessage.SeatBotTakeover(matchId, droppedSeatIndex, botHolding = true)
                onBotTakeoverReceived(takeover)
                if (now.isHost) transport?.broadcast(takeover)
            }
        }
    }

    private fun handleTransportReconnected() {
        val cur = _roomState.value
        if (!cur.isActive) return
        val matchId = activeMatchId
        // On a direct link, such as the same Wi-Fi, it's the Host that this device has reached again.
        val back = setOfNotNull(localPeerId, cur.hostPeerId.takeIf { it.isNotBlank() && stillReaches(it) })
        if (matchId != null && !cur.isHost) {
            _roomState.update {
                it.copy(
                    disconnectedPeerIds = it.disconnectedPeerIds - back,
                    statusMessage = if (it.hostIsAway && it.hostPeerId !in back) it.statusMessage else "Reconnected — requesting table state resync..."
                )
            }
            requestResync(matchId)
            onAutoResyncNeeded(matchId)
        } else if (matchId == null && cur.isHost && (transport as? RemoteRelayTransport)?.isStarTopology != true) {
            synchronized(takeoverLock) {
                lobbyReconnectedAfterOutage = true
                // The others may have spoken before this device finished reconnecting.
                followMatchIfWitnessed()
            }
        } else if (!cur.isHost && cur.roomCode.isNotBlank()) {
            _roomState.update {
                it.copy(
                    disconnectedPeerIds = it.disconnectedPeerIds - back,
                    statusMessage = if (it.hostIsAway && it.hostPeerId !in back) it.statusMessage else "Reconnected to Room ${it.roomCode}"
                )
            }
            transport?.broadcast(localHello(cur))
        }
    }

    private fun handleIncoming(fromPeerId: String, msg: TableMessage) {
        // A Seat's placeholder names no Player: nothing sent under one is trusted, whatever the link.
        if (MixedSeatHub.isPlaceholderPeerId(fromPeerId)) return
        val cur = _roomState.value
        if (fromPeerId.isNotBlank() && fromPeerId == cur.hostPeerId) hostEverReached = true
        when (msg) {
            is TableMessage.PeerHello -> {
                if (fromPeerId.isNotBlank() && msg.peerId != fromPeerId) return
                tableSession?.dispatchMessage(fromPeerId, msg)
                val cleanName = BotIdentityCatalog.sanitizeHumanName(msg.displayName, fallback = "Player")
                // Only a Player's return ends their drop's grace (below); a Spectator greeting leaves it running.
                var greetingReachesNow = false
                _roomState.update { state ->
                    state.copy(
                        peersWithoutBallots = if (msg.signsBallots || msg.isSpectator) state.peersWithoutBallots - msg.peerId else state.peersWithoutBallots + msg.peerId,
                        browserPeers = if (msg.isBrowserGuest) state.browserPeers + msg.peerId else state.browserPeers - msg.peerId,
                        greetedPeers = state.greetedPeers + msg.peerId
                    )
                }
                // Under the takeover lock too, so a Seat bind's check can't read the role mid-change.
                if (msg.isSpectator) synchronized(takeoverLock) {
                    _roomState.update { state ->
                        if (state.spectators.none { it.peerId == msg.peerId } && state.spectators.size >= MAX_PEERS_OR_SPECTATORS) {
                            state
                        } else {
                            val updatedSpecs = (state.spectators.filterNot { it.peerId == msg.peerId } +
                                Spectator(msg.peerId, cleanName))
                            // A role change (e.g. a default player greeting followed by the spectator one)
                            // moves the peer out of the seated-player roster in the same state change.
                            state.copy(
                                spectators = updatedSpecs,
                                connectedPeers = state.connectedPeers - msg.peerId,
                                readyPeers = state.readyPeers - msg.peerId,
                                claimedSeats = state.claimedSeats.filterValues { it != msg.peerId },
                                statusMessage = "$cleanName is spectating Room ${state.roomCode}"
                            )
                        }
                    }
                } else synchronized(takeoverLock) {
                    // Their drop's grace ends only if they really reach us now: a greeting read after a
                    // newer drop cancels nothing and leaves the drop marked, which that drop's timer needs.
                    val reachesNow = stillReaches(msg.peerId)
                    greetingReachesNow = reachesNow
                    if (reachesNow) cancelPendingTakeover(msg.peerId)
                    _roomState.update { state ->
                        if (!state.connectedPeers.containsKey(msg.peerId) && state.connectedPeers.size >= MAX_PEERS_OR_SPECTATORS) {
                            state
                        } else {
                            val updated = state.connectedPeers + (msg.peerId to cleanName)
                            state.copy(
                                connectedPeers = updated,
                                spectators = state.spectators.filterNot { it.peerId == msg.peerId },
                                disconnectedPeerIds = if (reachesNow) state.disconnectedPeerIds - msg.peerId else state.disconnectedPeerIds,
                                statusMessage = "$cleanName joined Room ${state.roomCode} (${updated.size} peers)"
                            )
                        }
                    }
                }
                // Host (or a former Mesh host that yielded) sends any pending migration and rules preview to peers (#60)
                val latest = _roomState.value
                tellAboutHost(msg.peerId)
                // Not to a Player seated in a Match in progress: they need its next Seat View, not the lobby.
                val seatedInMatch = activeMatchId != null && activeSeats.any { !it.isAi && it.peerId == msg.peerId }
                if (latest.isHost && !seatedInMatch && latest.previewPresetId != null && latest.syncedRulesetCode != null) {
                    transport?.sendToPeer(
                        msg.peerId,
                        TableMessage.LobbyRulesPreview(
                            roomCode = latest.roomCode,
                            presetId = latest.previewPresetId,
                            rulesetCode = latest.syncedRulesetCode,
                            seatCount = latest.previewSeatCount ?: 4
                        )
                    )
                }
                // After the preview, so someone who comes mid-match lands on the table rather than the lobby.
                if (msg.isSpectator || greetingReachesNow) onPeerGreeted(msg.peerId, cleanName)
            }
            is TableMessage.PeerReady -> {
                // Prevent a remote peer from forging another player's ready status or stealing their seat claim
                if (fromPeerId.isNotBlank() && msg.peerId != fromPeerId) return
                tableSession?.dispatchMessage(fromPeerId, msg)
                _roomState.update { state ->
                    val nextReady = if (msg.ready) state.readyPeers + msg.peerId else state.readyPeers - msg.peerId
                    val nextClaimed = state.claimedSeats.toMutableMap().apply {
                        val owner = this[msg.claimedSeatIndex]
                        if (state.canClaimSeat(msg.peerId, msg.claimedSeatIndex) && (owner == null || owner == msg.peerId)) {
                            entries.removeAll { it.value == msg.peerId }
                            put(msg.claimedSeatIndex, msg.peerId)
                        }
                    }
                    state.copy(readyPeers = nextReady, claimedSeats = nextClaimed)
                }
            }
            is TableMessage.LobbyRulesPreview -> {
                if (cur.hostPeerId.isNotBlank() && fromPeerId.isNotBlank() && fromPeerId != cur.hostPeerId) return
                tableSession?.dispatchMessage(fromPeerId, msg)
                _roomState.update { state ->
                    state.copy(
                        syncedRulesetCode = msg.rulesetCode,
                        previewPresetId = msg.presetId,
                        previewSeatCount = msg.seatCount.coerceIn(2, 32),
                        statusMessage = "Host selected ${msg.presetId} (${msg.seatCount} seats)"
                    )
                }
                onRulesPreviewReceived(msg)
            }
            is TableMessage.LobbySync -> {
                // Enforce host authorization BEFORE forwarding to tableSession so a non-host peer
                // cannot tamper with session host/seat/fairPlay state.
                if (fromPeerId.isNotBlank() && msg.hostPeerId.isNotBlank() && msg.hostPeerId != fromPeerId) return
                if (cur.hostPeerId.isNotBlank() && fromPeerId.isNotBlank() && fromPeerId != cur.hostPeerId) return
                if (cur.isHost && fromPeerId.isNotBlank() && fromPeerId != localPeerId) return
                tableSession?.dispatchMessage(fromPeerId, msg)
                setActiveMatchId(msg.matchId)
                activeSeats = msg.seats
                val peerNames = msg.seats.filter { !it.isAi }.associate { it.peerId to it.displayName }
                _roomState.update { state ->
                    val amSpectator = msg.spectators.any { it.peerId == localPeerId } ||
                        (state.isSpectator && msg.seats.none { it.peerId == localPeerId })
                    state.copy(
                        hostPeerId = msg.hostPeerId,
                        isHost = msg.hostPeerId == localPeerId,
                        isSpectator = amSpectator,
                        fairPlayMode = msg.fairPlayMode,
                        syncedRulesetCode = msg.rulesetCode,
                        connectedPeers = state.connectedPeers + peerNames,
                        spectators = msg.spectators,
                        botHeldSeats = emptySet(),
                        disconnectedPeerIds = emptySet(),
                        statusMessage = "Host started Match (${msg.seats.size} seats • ${msg.fairPlayMode.shortBadge})"
                    )
                }
                onLobbySynced(msg)
            }
            is TableMessage.SeatMove -> {
                if (activeMatchId != null && msg.matchId != activeMatchId) return
                val encodedSeat = msg.encodedAction.split(":", limit = 3).getOrNull(1)?.toIntOrNull()
                if (encodedSeat == null || encodedSeat != msg.seatIndex) return
                val targetSeat = activeSeats.firstOrNull { it.seatIndex == msg.seatIndex }
                if (targetSeat != null && fromPeerId.isNotBlank()) {
                    val isSeatOwner = !targetSeat.isAi && targetSeat.peerId == fromPeerId
                    val fromHost = cur.hostPeerId.isNotBlank() && fromPeerId == cur.hostPeerId
                    val isHostActingForManagedSeat = fromHost &&
                        (targetSeat.isAi || msg.seatIndex in cur.botHeldSeats ||
                            targetSeat.peerId.isBlank() || targetSeat.peerId.startsWith("web-seat-"))
                    // On a mixed table the Hub passes on moves for Seats this device can't hear directly
                    // (its own screen Seats, turn-code Seats, and Players on another connection). It never
                    // speaks for this device's own Seat.
                    val isHubRelayingOtherSeat = fromHost && !cur.isHost && targetSeat.peerId != localPeerId
                    if (!isSeatOwner && !isHostActingForManagedSeat && !isHubRelayingOtherSeat) {
                        // Reject unauthorized move spoofing another player's seat
                        return
                    }
                }
                tableSession?.dispatchMessage(fromPeerId, msg)
                // Only the Hub applies moves; Guests see them in their next Seat View. The Hub doesn't pass
                // moves on, since a move can name cards other Players mustn't see.
                if (!cur.isHost) return
                val accept = acceptRemoteSeatMove
                if (accept != null) {
                    // Moves arrive on several connection threads; the Hub applies them one at a time.
                    synchronized(seatMoveLock) {
                        // Checked again where the move is applied: a Seat handed to someone else after the
                        // check above no longer takes this sender's moves.
                        val stillOwner = fromPeerId.isBlank() || activeSeats.any {
                            it.seatIndex == msg.seatIndex && !it.isAi && it.peerId == fromPeerId
                        }
                        if (!stillOwner) return
                        accept(msg.matchId, msg.seatIndex, msg.encodedAction, msg.sequenceNumber)
                    }
                }
                onRemoteSeatMove(msg.matchId, msg.seatIndex, msg.encodedAction)
            }
            is TableMessage.HouseRuleProposal -> {
                val expectedMatchId = activeMatchId.orEmpty()
                if (expectedMatchId.isNotEmpty() && msg.matchId.isNotEmpty() && msg.matchId != expectedMatchId) return
                val relayedByHost = fromPeerId.isNotBlank() && msg.proposedByPeerId != fromPeerId && isRelayedByHost(fromPeerId)
                if (fromPeerId.isNotBlank() && msg.proposedByPeerId != fromPeerId && !relayedByHost) return
                // Every ballot from another device must be signed, whatever the table's deal mode: a
                // relayed one is checked by each Guest, so the Hub can't accept what they would refuse.
                val remote = fromPeerId.isNotBlank() && fromPeerId != localPeerId
                if ((remote || msg.signatureHex.isNotBlank()) && !HouseRuleAuth.verifyProposal(msg, expectedMatchId)) return
                tableSession?.dispatchMessage(fromPeerId, msg)
                registerProposal(msg)
                relayFromGuest(fromPeerId, msg)
                drainEarlyVotes(msg.proposalId)
            }
            is TableMessage.HouseRuleVote -> handleHouseRuleVote(fromPeerId, msg)
            is TableMessage.ResyncRequest -> {
                if (fromPeerId.isNotBlank() && msg.peerId != fromPeerId) return
                tableSession?.dispatchMessage(fromPeerId, msg)
                resendUnconfirmedHandover(fromPeerId)
                val cleanName = BotIdentityCatalog.sanitizeHumanName(msg.displayName, fallback = "Player")
                var seatWaitsForThem = false
                // Under the takeover lock, so an expiring grace timer can't re-hold the Seat after this.
                synchronized(takeoverLock) {
                    // Only a returning Player rejoins the Player roster; a Spectator's resync leaves it alone.
                    // Read here, with the drop and any reassignment it races settled under this same lock.
                    val ownsSeat = activeSeats.any { !it.isAi && it.peerId == msg.peerId }
                    // As for a greeting: only a Player (not a Spectator) who reaches us now returns to
                    // their Seat. Anyone else's resync just gets a view: their drop and its grace stand.
                    val returningPlayer = ownsSeat && stillReaches(msg.peerId) &&
                        _roomState.value.spectators.none { it.peerId == msg.peerId }
                    if (returningPlayer) cancelPendingTakeover(msg.peerId)
                    // A Player with no Seat yet may have one waiting for them (a reconnect inside a
                    // Match resyncs instead of greeting): the Hub binds it below, as for a greeting.
                    seatWaitsForThem = !ownsSeat && stillReaches(msg.peerId) &&
                        _roomState.value.spectators.none { it.peerId == msg.peerId }
                    _roomState.update { state ->
                        state.copy(
                            connectedPeers = if (returningPlayer || (!ownsSeat && msg.peerId in state.connectedPeers)) {
                                state.connectedPeers + (msg.peerId to cleanName)
                            } else state.connectedPeers,
                            disconnectedPeerIds = if (returningPlayer || !ownsSeat) state.disconnectedPeerIds - msg.peerId else state.disconnectedPeerIds,
                            statusMessage = if (returningPlayer) "$cleanName reconnected — syncing table" else state.statusMessage
                        )
                    }
                }
                // Before the resync answer, so it already shows the Seat they took.
                if (seatWaitsForThem) onPeerGreeted(msg.peerId, cleanName)
                onResyncRequested(fromPeerId, msg)
            }
            is TableMessage.ResyncState -> {
                if (cur.hostPeerId.isNotBlank() && fromPeerId.isNotBlank() && fromPeerId != cur.hostPeerId) return
                tableSession?.dispatchMessage(fromPeerId, msg)
                setActiveMatchId(msg.matchId)
                activeSeats = msg.seats
                val peerNames = msg.seats.filter { !it.isAi }.associate { it.peerId to it.displayName }
                _roomState.update { state ->
                    state.copy(
                        connectedPeers = state.connectedPeers + peerNames,
                        spectators = msg.spectators,
                        botHeldSeats = msg.botHeldSeats,
                        disconnectedPeerIds = state.disconnectedPeerIds - localPeerId - state.hostPeerId,
                        syncedRulesetCode = msg.rulesetCode,
                        statusMessage = "Resynced Deal #${msg.dealNumber} (${msg.actionHistory.size} actions)"
                    )
                }
                onResyncStateReceived(msg)
            }
            is TableMessage.SeatView -> {
                // Only the Hub's views count, and never on the Hub itself.
                if (cur.isHost) return
                if (cur.hostPeerId.isNotBlank() && fromPeerId.isNotBlank() && fromPeerId != cur.hostPeerId) return
                setActiveMatchId(msg.matchId)
                unconfirmedHandover = null
                awaitingNewHub = false
                // A Host who sends the table is there.
                _roomState.update { state -> state.copy(disconnectedPeerIds = state.disconnectedPeerIds - localPeerId - state.hostPeerId) }
                onSeatViewReceived(msg)
                noteAiShown()
            }
            is TableMessage.TableHandover -> handleTableHandover(fromPeerId, msg)
            is TableMessage.SeatBotTakeover -> {
                if (cur.isHost) return handleSeatLeftToAi(fromPeerId, msg)
                if (cur.hostPeerId.isNotBlank() && fromPeerId.isNotBlank() && fromPeerId != cur.hostPeerId) return
                // How a browser Hub lets a device go that has no Seat (any more).
                if (msg.seatIndex < 0) {
                    if (fromPeerId.isNotBlank() && fromPeerId == cur.hostPeerId) onSeatRefused()
                    return
                }
                tableSession?.dispatchMessage(fromPeerId, msg)
                _roomState.update { state ->
                    val nextHeld = if (msg.botHolding) state.botHeldSeats + msg.seatIndex else state.botHeldSeats - msg.seatIndex
                    state.copy(botHeldSeats = nextHeld)
                }
                onBotTakeoverReceived(msg)
                noteAiShown()
            }
            is TableMessage.HostMigration -> handleHostMigration(fromPeerId, msg)
            is TableMessage.Callout -> handleCallout(fromPeerId, msg)
            else -> {
                tableSession?.dispatchMessage(fromPeerId, msg)
            }
        }
    }

    /** A Guest lets an AI play their own Seat, or takes it back. */
    private fun handleSeatLeftToAi(fromPeerId: String, msg: TableMessage.SeatBotTakeover) = synchronized(takeoverLock) {
        if (fromPeerId.isBlank() || msg.matchId != activeMatchId) return@synchronized
        if (activeSeats.none { it.seatIndex == msg.seatIndex && !it.isAi && it.peerId == fromPeerId }) return@synchronized
        broadcastBotTakeover(msg.matchId, msg.seatIndex, msg.botHolding)
        onBotTakeoverReceived(msg)
    }

    private fun resetHostAuthority() {
        handoffChain = emptyList()
        replacedHosts = emptyList()
        refusedClaim = null
        provenHost = null
        hostEverReached = false
        lobbyReconnectedAfterOutage = false
        offeredTable = null
        unconfirmedHandover = null
        awaitingNewHub = false
        synchronized(matchWitnesses) { matchWitnesses.clear() }
    }

    /** Players (other than this one) who could host this room now: here, seated, and in the app. */
    private fun hostCandidates(): Set<String> {
        val room = _roomState.value
        val members = transport?.roomMemberIds() ?: return room.connectedPeers.keys - localPeerId
        return room.connectedPeers.keys.filterTo(linkedSetOf()) { id ->
            id.isNotBlank() && id != localPeerId && id in members && !isSeatPlaceholder(id) &&
                id !in room.disconnectedPeerIds && id !in room.browserPeers &&
                room.spectators.none { it.peerId == id }
        }
    }

    /**
     * Players the Host can hand this lobby or Match to, as peer ID to name. Empty where guests reach only the
     * Host, unless the relay can move the room's host seat.
     */
    fun hostTransferTargets(): Map<String, String> {
        val room = _roomState.value
        val live = transport ?: return emptyMap()
        if (!room.isActive || !room.isHost) return emptyMap()
        if (live.guestsReachOnlyHost && live !is RemoteRelayTransport) return emptyMap()
        val reachable = live.connectedPeerIds()
        if (activeMatchId != null) return tableTransferTargets(room, reachable)
        return hostCandidates().filter { it in reachable }.associateWith { room.connectedPeers[it].orEmpty() }
    }

    /**
     * [hostTransferTargets] during a Match: seated Players in the app. Empty if anyone at the table, here or
     * expected back, couldn't follow it to a new Hub (a browser on this device's Wi-Fi page, say).
     */
    private fun tableTransferTargets(room: MultiplayerRoomState, reachable: Set<String>): Map<String, String> {
        if (tableHandover?.canMove() != true) return emptyMap()
        val players = activeSeats.filter { !it.isAi && it.peerId != localPeerId }
        val everyone = players.map { it.peerId } + room.spectators.map { it.peerId } + reachable
        if (everyone.any { it != localPeerId && it !in room.greetedPeers }) return emptyMap()
        return players
            .filter { !it.sittingOut && it.peerId in reachable && it.peerId !in room.disconnectedPeerIds && it.peerId !in room.browserPeers }
            .associate { it.peerId to it.displayName }
    }

    /**
     * Hands the lobby to [peerId], or the Match in progress along with its cards. Returns false if they can't
     * host it now. A Match moves only once their device has shown it can run the table.
     */
    fun transferHostTo(peerId: String): Boolean {
        val name = hostTransferTargets()[peerId] ?: return false
        if (activeMatchId != null) return offerTable(peerId, name)
        val relay = transport as? RemoteRelayTransport
        if (relay != null && relay.isStarTopology) {
            // Guests reach only whoever the relay calls host, so the relay moves first. The new Host then
            // shows each guest the signed handoff.
            relay.requestHostTransfer(peerId, name) { moved ->
                if (transport !== relay) return@requestHostTransfer
                if (moved) handOver(peerId) else reportError("Couldn't make $name the host. Try again.")
            }
            return true
        }
        if (!handOver(peerId)) return false
        // Keeps the relay's room listing and host seat in step.
        relay?.requestHostTransfer(peerId, name) {}
        return true
    }

    private fun handOver(peerId: String): Boolean = synchronized(takeoverLock) {
        val room = _roomState.value
        if (!room.isActive || !room.isHost || activeMatchId != null) return false
        val handoff = HostHandoffAuth.grant(profile, room.roomCode, peerId, room.hostTerm + 1, replacedHosts)
        transport?.sendToPeer(peerId, handoff)
        transport?.broadcast(handoff)
        followNewHost(handoff)
        true
    }

    /**
     * Called as this device leaves the room: a Host hands its lobby to another Player first, so the
     * others aren't left waiting for a Host who isn't coming back.
     */
    fun handOffBeforeLeaving() {
        // Passing on a Match shows its cards to that Player, so the Host has to ask for it.
        if (activeMatchId != null) return
        val targets = hostTransferTargets()
        val successor = targets.keys.minOrNull() ?: return
        val relay = transport as? RemoteRelayTransport
        // No answer to wait for: the relay handles this before the handoff that follows on the same link.
        relay?.requestHostTransfer(successor, targets[successor].orEmpty()) {}
        handOver(successor)
    }

    private fun handoverFailed(message: String) {
        reportError(message)
        tableHandover?.tell(message)
    }

    /** Asks [peerId]'s device to try the table. [handleTableHandover] goes on when it answers. */
    private fun offerTable(peerId: String, name: String): Boolean {
        val port = tableHandover ?: return false
        val matchId = activeMatchId ?: return false
        val table = port.underTableLocks { port.pack(peerId) }
        if (table == null) {
            handoverFailed("This table can't change host right now. Try again after the next move.")
            return false
        }
        val offer = OfferedTable(peerId, name, UUID.randomUUID().toString(), table.fingerprint)
        offeredTable = offer
        transport?.sendToPeer(peerId, TableMessage.TableHandover(matchId, offer.id, table.state, table.pendingRulesetCode))
        scheduleAfter(HANDOVER_ANSWER_MS) {
            if (offeredTable === offer) {
                offeredTable = null
                handoverFailed("$name's device didn't answer, so you're still the host.")
            }
        }
        return true
    }

    private fun handleTableHandover(fromPeerId: String, msg: TableMessage.TableHandover) {
        val cur = _roomState.value
        if (fromPeerId.isBlank() || msg.matchId != activeMatchId) return
        if (cur.isHost) return handleOfferAnswer(fromPeerId, msg)
        if (msg.state == null || cur.isSpectator || fromPeerId != cur.hostPeerId) return
        if (msg.handoff != null) return takeOverTable(fromPeerId, msg, msg.handoff ?: return)
        val answer = tableHandover?.fingerprintOf(msg).orEmpty()
        transport?.sendToPeer(fromPeerId, TableMessage.TableHandover(msg.matchId, msg.handoverId, fingerprint = answer))
    }

    private fun handleOfferAnswer(fromPeerId: String, msg: TableMessage.TableHandover) {
        val offer = offeredTable?.takeIf { it.peerId == fromPeerId && it.id == msg.handoverId } ?: return
        offeredTable = null
        if (msg.fingerprint != offer.fingerprint) {
            // A different app version would deal or score this Match differently.
            handoverFailed("${offer.name}'s app can't take over this table. Make sure you both have the latest version.")
            return
        }
        val relay = transport as? RemoteRelayTransport
        if (relay != null && relay.isStarTopology) {
            // As in the lobby, the relay moves first. Until the table follows, no Guest's move can reach it.
            relay.requestHostTransfer(offer.peerId, offer.name) { moved ->
                if (transport !== relay) return@requestHostTransfer
                if (moved) handOverTable(offer) else handoverFailed("Couldn't make ${offer.name} the host. Try again.")
            }
            return
        }
        if (!stillReaches(offer.peerId)) return handoverFailed("${offer.name} disconnected, so you're still the host.")
        if (handOverTable(offer)) relay?.requestHostTransfer(offer.peerId, offer.name) {}
    }

    /** Sends the table as it is now to its new Hub. This device is a Guest from here on. */
    private fun handOverTable(offer: OfferedTable): Boolean {
        val port = tableHandover ?: return false
        return port.underTableLocks {
            synchronized(takeoverLock) {
                val room = _roomState.value
                val matchId = activeMatchId
                if (!room.isActive || !room.isHost || matchId == null) return@synchronized false
                val table = port.pack(offer.peerId)
                if (table == null) {
                    handoverFailed("This table can't change host right now. Try again after the next move.")
                    return@synchronized false
                }
                val handoff = HostHandoffAuth.grant(profile, room.roomCode, offer.peerId, room.hostTerm + 1, replacedHosts)
                val sent = TableMessage.TableHandover(matchId, offer.id, table.state, table.pendingRulesetCode, handoff = handoff)
                transport?.sendToPeer(offer.peerId, sent)
                unconfirmedHandover = offer.peerId to sent
                transport?.broadcast(handoff)
                port.becomeGuest()
                followNewHost(handoff)
                port.tell("${offer.name} is now the host.")
                true
            }
        }
    }

    /** [peerId] is back: if it may have missed the table this device handed it, send it again. */
    private fun resendUnconfirmedHandover(peerId: String) {
        unconfirmedHandover?.takeIf { it.first == peerId }?.let { (hub, table) -> transport?.sendToPeer(hub, table) }
    }

    /** The Hub handed this device the table: run it from here. */
    private fun takeOverTable(fromPeerId: String, msg: TableMessage.TableHandover, handoff: TableMessage.HostMigration) {
        val port = tableHandover ?: return
        port.underTableLocks {
            synchronized(takeoverLock) {
                val cur = _roomState.value
                val valid = !cur.isHost && fromPeerId == cur.hostPeerId && msg.matchId == activeMatchId &&
                    handoff.newHostPeerId == localPeerId && handoff.grantedByPeerId == fromPeerId &&
                    handoff.term > cur.hostTerm && handoff.term <= cur.hostTerm.toLong() + MAX_HOST_TERM_JUMP &&
                    HostHandoffAuth.verify(handoff, cur.roomCode)
                if (!valid || !port.becomeHub(msg)) return@synchronized
                val state = msg.state ?: return@synchronized
                activeSeats = state.seats
                _roomState.update { room ->
                    room.copy(
                        spectators = state.spectators,
                        botHeldSeats = state.botHeldSeats,
                        connectedPeers = room.connectedPeers + state.seats.filter { !it.isAi }.associate { it.peerId to it.displayName }
                    )
                }
                followNewHost(handoff)
                // Players who aren't connected to this device yet get the usual time to appear. In a Star
                // room that is everyone but the old Hub, and they follow within moments.
                for (seat in state.seats) {
                    if (seat.isAi || seat.peerId == localPeerId || seat.seatIndex in state.botHeldSeats || stillReaches(seat.peerId)) continue
                    _roomState.update { it.copy(disconnectedPeerIds = it.disconnectedPeerIds + seat.peerId) }
                    holdSeatForReturn(seat.peerId, seat.seatIndex, seat.displayName, msg.matchId)
                }
                port.tell("You're now the host. The match pauses for everyone if you leave.")
            }
        }
    }

    /** This Host's statement of its own authority. */
    private fun currentHostClaim(): TableMessage.HostMigration {
        val room = _roomState.value
        return TableMessage.HostMigration(
            matchId = activeMatchId ?: room.roomCode,
            newHostPeerId = room.hostPeerId,
            term = room.hostTerm,
            replacedHostPeerIds = replacedHosts
        )
    }

    /** Tells [peerId], who just connected or greeted us, who hosts the room if that has changed since it opened. */
    private fun tellAboutHost(peerId: String) {
        if (peerId.isBlank() || peerId == localPeerId) return
        val room = _roomState.value
        if (!room.isActive || room.hostTerm == 0) return
        val chain = handoffChain
        when {
            room.isHost -> {
                chain.forEach { transport?.sendToPeer(peerId, it) }
                transport?.sendToPeer(peerId, currentHostClaim())
            }
            // A replaced Host is back and the Match has started: say so, since they need more than the
            // new Host's word for it.
            activeMatchId != null -> if (peerId in replacedHosts) transport?.sendToPeer(peerId, currentHostClaim())
            // A newcomer greets the Host the relay names, who may be this device, having handed over.
            chain.any { it.grantedByPeerId == localPeerId } -> if (peerId != room.hostPeerId) {
                chain.forEach { transport?.sendToPeer(peerId, it) }
            }
        }
    }

    /**
     * The new Host takes the first Seat, as a Host always does. The old one takes the Seat they had claimed,
     * unless they've gone.
     */
    private fun seatsUnderNewHost(claims: Map<Int, String>, oldHost: String, newHost: String, oldHostGone: Boolean): Map<Int, String> {
        val vacated = claims.entries.firstOrNull { it.value == newHost }?.key
        val next = claims.filterValues { it != newHost && it != oldHost }.toMutableMap()
        next[0] = newHost
        if (!oldHostGone && oldHost.isNotBlank() && vacated != null && vacated != 0) next[vacated] = oldHost
        return next
    }

    /** Applies an accepted change of Host. Call it under [takeoverLock]. */
    private fun followNewHost(msg: TableMessage.HostMigration) {
        val before = _roomState.value
        val newHost = msg.newHostPeerId
        val amNewHost = newHost == localPeerId
        tableSession?.followHost(newHost, msg.term)
        lobbyReconnectedAfterOutage = false
        refusedClaim = null
        provenHost = null
        synchronized(matchWitnesses) { matchWitnesses.clear() }
        replacedHosts = msg.replacedHostPeerIds.filter { it != newHost }
        handoffChain = if (msg.grantedByPeerId.isBlank()) emptyList() else extendChain(handoffChain, msg)
        // A Host who is here speaks for the room; an absent one is only a name the relay gave.
        hostEverReached = amNewHost || stillReaches(newHost)
        val newHostName = before.connectedPeers[newHost] ?: newHost.take(8)
        _roomState.update { state ->
            state.copy(
                isHost = amNewHost,
                hostPeerId = newHost,
                hostTerm = msg.term,
                connectedPeers = if (newHost in state.connectedPeers) state.connectedPeers else state.connectedPeers + (newHost to UNNAMED_HOST),
                disconnectedPeerIds = if (hostEverReached) state.disconnectedPeerIds - newHost else state.disconnectedPeerIds,
                readyPeers = state.readyPeers + newHost,
                claimedSeats = if (newHost != before.hostPeerId) {
                    seatsUnderNewHost(state.claimedSeats, before.hostPeerId, newHost, before.hostPeerId in state.disconnectedPeerIds)
                } else {
                    state.claimedSeats
                },
                statusMessage = if (amNewHost) "You are now the Table Host (Term #${msg.term})" else "Host migrated to $newHostName (Term #${msg.term})"
            )
        }
        when {
            amNewHost -> transport?.connectedPeerIds().orEmpty().forEach { tellAboutHost(it) }
            // A Host greets nobody, so its guests meet it as a Player only now.
            before.isHost -> (transport?.connectedPeerIds().orEmpty() + newHost).forEach { sendPeerHelloNow(it) }
            newHost != before.hostPeerId -> sendPeerHelloNow(newHost)
        }
        val matchId = activeMatchId
        if (matchId != null && !amNewHost && newHost != before.hostPeerId) {
            // The new Hub answers with this device's Seat View, which also settles a move the old one never got.
            awaitingNewHub = true
            requestResync(matchId)
        }
        onHostMigrated(newHost, msg.term)
    }

    /**
     * [chain] followed by [handoff], without the detour when the lobby comes back to an earlier Host. The
     * handoff that brought it back stays: its higher term stops anyone in the detour from replaying theirs.
     */
    private fun extendChain(chain: List<TableMessage.HostMigration>, handoff: TableMessage.HostMigration): List<TableMessage.HostMigration> {
        val earlier = chain.indexOfFirst { it.grantedByPeerId == handoff.newHostPeerId }
        return (if (earlier >= 0) chain.take(earlier) else chain) + handoff
    }

    /**
     * Who hosts the room, by these rules (once this device's Match has started, only the first applies):
     * - A Host hands over by a signed message, which counts even when it arrives through someone else.
     * - A Host who drops is replaced by election, and takes the lobby back on return: the elected Host
     *   steps down for them. So a returning Host never loses the lobby on its own say-so or a guest's.
     * - Only a Match started meanwhile outranks a returning Host, and only when most of the room says so.
     */
    private fun handleHostMigration(fromPeerId: String, msg: TableMessage.HostMigration): Unit = synchronized(takeoverLock) {
        val cur = _roomState.value
        val newHost = msg.newHostPeerId
        if (newHost.isBlank() || isSeatPlaceholder(newHost)) return
        // A term far ahead is no real handoff; accepting it could use up the terms.
        if (msg.term > cur.hostTerm.toLong() + MAX_HOST_TERM_JUMP) return
        if (cur.isHost) return handleHostMigrationAsHost(fromPeerId, msg)
        // A handoff is signed for the room, mid-match too.
        if (activeMatchId != null && msg.matchId != activeMatchId && msg.matchId != cur.roomCode) return
        // The Match itself comes with [TableMessage.TableHandover]; without it this device can't be its Hub.
        if (activeMatchId != null && newHost == localPeerId) return
        val fromHost = cur.hostPeerId.isNotBlank() && fromPeerId == cur.hostPeerId
        if (fromHost && newHost == cur.hostPeerId) {
            // The Host restating its own authority: nothing changes but the term and its history.
            if (msg.term < cur.hostTerm) return
            if (msg.grantedByPeerId.isBlank()) replacedHosts = msg.replacedHostPeerIds
            tableSession?.followHost(newHost, msg.term)
            _roomState.update { it.copy(hostTerm = msg.term) }
            // It may have been named before it had the table, and dropped what this device asked it then.
            if (awaitingNewHub) activeMatchId?.let { matchId ->
                sendPeerHelloNow(newHost)
                requestResync(matchId)
            }
            return
        }
        if (msg.term <= cur.hostTerm) return
        val targetIsEligibleSeat = activeSeats.isEmpty() ||
            activeSeats.any { !it.isAi && !it.sittingOut && it.peerId == newHost }
        if (!targetIsEligibleSeat) return
        val signedByHost = cur.hostPeerId.isNotBlank() &&
            msg.grantedByPeerId == cur.hostPeerId && HostHandoffAuth.verify(msg, cur.roomCode)
        if (fromHost || signedByHost) return followNewHost(msg)

        // What's left is a peer saying it was elected. Mid-match only the Hub holds the deal (Guests see
        // Seat Views), so there the Match waits for its Hub instead.
        if (activeMatchId != null || (fromPeerId.isNotBlank() && fromPeerId != newHost)) return
        if (cur.spectators.any { it.peerId == newHost } || newHost in cur.browserPeers) return
        val members = transport?.roomMemberIds()
        val hostIsHere = cur.hostPeerId.isNotBlank() && cur.hostPeerId !in cur.disconnectedPeerIds &&
            (members == null || cur.hostPeerId in members)
        val expected = if (cur.hostPeerId.isBlank() || !hostEverReached) {
            // Joined after the election, so this device can't judge it: the room has already settled.
            newHost
        } else {
            electBackupHost(activeSeats, cur.disconnectedPeerIds + cur.hostPeerId, oldHostPeerId = cur.hostPeerId)
        }
        if (!hostIsHere && (expected == null || expected == newHost)) return followNewHost(msg)
        refusedClaim = msg
        if (!hostIsHere) {
            // Whoever this device expected may be following the claimant already. Give them a moment.
            scheduleAfter(ELECTION_SETTLE_MS) {
                synchronized(takeoverLock) {
                    val now = _roomState.value
                    if (refusedClaim === msg && activeMatchId == null && !now.isHost &&
                        now.hostPeerId == cur.hostPeerId && !stillReaches(now.hostPeerId) && stillReaches(newHost)
                    ) followNewHost(msg)
                }
            }
        }
    }

    /** [handleHostMigration] on the device that hosts, as far as it knows. Runs under [takeoverLock]. */
    private fun handleHostMigrationAsHost(fromPeerId: String, msg: TableMessage.HostMigration) {
        val cur = _roomState.value
        val newHost = msg.newHostPeerId
        if (newHost == localPeerId) {
            // Someone who stood in for this Host stepped down, or an old handoff to it was repeated.
            if (msg.term > cur.hostTerm) {
                tableSession?.followHost(localPeerId, msg.term)
                _roomState.update { it.copy(hostTerm = msg.term) }
            }
            return
        }
        val claimed = fromPeerId == newHost && msg.grantedByPeerId.isBlank()
        val aboutLobby = msg.matchId == cur.roomCode
        if (activeMatchId != null) {
            // Too late to step down: this device holds the deal.
            if (claimed && aboutLobby && newHost in replacedHosts) transport?.sendToPeer(fromPeerId, currentHostClaim())
            return
        }
        if (!aboutLobby) {
            if (localPeerId in msg.replacedHostPeerIds) hearMatchWitness(fromPeerId, msg)
            return
        }
        val grantor = msg.grantedByPeerId
        if (grantor.isNotBlank() && (grantor in replacedHosts || grantor == provenHost) && HostHandoffAuth.verify(msg, cur.roomCode)) {
            provenHost = newHost
            return
        }
        if (!claimed || cur.spectators.any { it.peerId == newHost }) return
        when {
            // They were elected while this Host was away. It's back, so it says so and they step down.
            localPeerId in msg.replacedHostPeerIds -> transport?.sendToPeer(fromPeerId, currentHostClaim())
            newHost == provenHost -> stepDownFor(msg, msg.replacedHostPeerIds)
            newHost in replacedHosts -> stepDownFor(msg, replacedHosts.takeWhile { it != newHost })
            // Two elections in one outage: the one nearer the original Host stands, then the lower ID.
            replacedHosts.isNotEmpty() && msg.replacedHostPeerIds.isNotEmpty() ->
                if (msg.term < cur.hostTerm || (msg.term == cur.hostTerm && newHost < localPeerId)) {
                    stepDownFor(msg, msg.replacedHostPeerIds)
                } else {
                    transport?.sendToPeer(fromPeerId, currentHostClaim())
                }
        }
    }

    /** Hands the lobby to the Host [claim] names, whose claim outranks this elected Host's. */
    private fun stepDownFor(claim: TableMessage.HostMigration, replaced: List<String>) {
        val room = _roomState.value
        val handoff = HostHandoffAuth.grant(
            profile, room.roomCode, claim.newHostPeerId, maxOf(room.hostTerm, claim.term) + 1, replaced
        )
        transport?.sendToPeer(claim.newHostPeerId, handoff)
        transport?.broadcast(handoff)
        followNewHost(handoff)
    }

    /**
     * Counts [witness]'s word that the room started a Match without this returning Host. It gives way once
     * more than half of the others in the room say the same.
     */
    private fun hearMatchWitness(witness: String, msg: TableMessage.HostMigration) {
        if (witness.isBlank()) return
        synchronized(matchWitnesses) {
            if (msg !in matchWitnesses && matchWitnesses.size >= MAX_PEERS_OR_SPECTATORS) return
            matchWitnesses.getOrPut(msg) { mutableSetOf() } += witness
        }
        followMatchIfWitnessed()
    }

    /** Only a Host who has been away gives way: one who never lost its link knows who hosts. */
    private fun followMatchIfWitnessed() {
        if (!lobbyReconnectedAfterOutage || activeMatchId != null) return
        val others = transport?.roomMemberIds().orEmpty() - localPeerId
        val agreed = synchronized(matchWitnesses) {
            matchWitnesses.entries.firstOrNull { (msg, who) -> who.count { it in others } * 2 > others.size && stillReaches(msg.newHostPeerId) }?.key
        }
        if (agreed != null) followNewHost(agreed)
    }

    /** [seats] is one read of the Seat roster, so a whole tally judges every voter by the same roster. */
    private fun isEligibleVoter(peerId: String, cur: MultiplayerRoomState, seats: List<Seat> = activeSeats): Boolean {
        if (peerId.isBlank()) return false
        if (cur.spectators.any { it.peerId == peerId }) return false
        if (seats.isNotEmpty()) {
            return seats.any { !it.isAi && !it.sittingOut && it.peerId == peerId }
        }
        return peerId == localPeerId || peerId in cur.connectedPeers
    }

    private fun handleHouseRuleVote(fromPeerId: String, msg: TableMessage.HouseRuleVote) {
        val cur = _roomState.value
        val relayedByHost = fromPeerId.isNotBlank() && msg.voterPeerId != fromPeerId && isRelayedByHost(fromPeerId)
        if (fromPeerId.isNotBlank() && msg.voterPeerId != fromPeerId && !relayedByHost) return
        val remote = fromPeerId.isNotBlank() && fromPeerId != localPeerId
        val needsSig = remote || msg.signatureHex.isNotBlank()
        var existingProposal = cur.activeRuleProposals.firstOrNull { it.proposalId == msg.proposalId }
        if (needsSig) {
            if (existingProposal == null) {
                // On a mesh table a vote can outrun its proposal. Hold it (bounded) and check it against
                // the proposal's digest once that arrives. Looked up again under the buffer's lock, which
                // the proposal's drain also takes after registering it, so the vote is either seen here
                // or drained there.
                val held = synchronized(earlyVotes) {
                    existingProposal = _roomState.value.activeRuleProposals.firstOrNull { it.proposalId == msg.proposalId }
                    if (existingProposal == null) holdEarlyVote(fromPeerId, msg)
                    existingProposal == null
                }
                if (held) return
            }
            val proposal = existingProposal ?: return
            if (proposal.digestHex.isBlank() || !HouseRuleAuth.verifyVote(msg, proposal.digestHex)) return
        }
        tableSession?.dispatchMessage(fromPeerId, msg)
        applyProposalVote(msg, requireMatchingDigest = needsSig || msg.proposalDigestHex.isNotBlank())
        relayFromGuest(fromPeerId, msg)
    }

    /**
     * Holds a vote whose proposal hasn't arrived. Only a vote its voter really signed is held (over the
     * digest it names; [drainEarlyVotes] checks that digest against the proposal), and each voter keeps at
     * most [MAX_EARLY_VOTES_PER_VOTER], so one device can't push other Players' votes out. A newer
     * revision for the same proposal and digest replaces an older one. Called under the buffer's lock.
     */
    private fun holdEarlyVote(fromPeerId: String, msg: TableMessage.HouseRuleVote) {
        val cur = _roomState.value
        if (msg.proposalId in cur.resolvedRuleProposalIds || !HouseRuleAuth.verifyVote(msg)) return
        if (activeSeats.isNotEmpty() && !isEligibleVoter(msg.voterPeerId, cur)) return
        val same = earlyVotes.firstOrNull { (_, v) ->
            v.proposalId == msg.proposalId && v.voterPeerId == msg.voterPeerId && v.proposalDigestHex == msg.proposalDigestHex
        }
        if (same != null) {
            if (same.second.revision >= msg.revision) return
            earlyVotes.remove(same)
        }
        val fromVoter = earlyVotes.filter { it.second.voterPeerId == msg.voterPeerId }
        if (fromVoter.size >= MAX_EARLY_VOTES_PER_VOTER) earlyVotes.remove(fromVoter.first())
        earlyVotes.add(fromPeerId to msg)
        while (earlyVotes.size > MAX_EARLY_VOTES) earlyVotes.removeAt(0)
    }

    /** Replays votes that arrived before [proposalId]; each is checked against the proposal now known. */
    private fun drainEarlyVotes(proposalId: String) {
        val ready = synchronized(earlyVotes) {
            val matching = earlyVotes.filter { it.second.proposalId == proposalId }
            earlyVotes.removeAll(matching)
            matching
        }
        for ((from, vote) in ready) handleHouseRuleVote(from, vote)
    }

    private fun registerProposal(msg: TableMessage.HouseRuleProposal) {
        val effectiveMatchId = msg.matchId.ifBlank { activeMatchId.orEmpty() }
        val digestHex = HouseRuleAuth.proposalDigestHex(
            effectiveMatchId,
            msg.proposedByPeerId,
            msg.proposalId,
            msg.key,
            msg.value
        )
        _roomState.update { cur ->
            // A proposal resolved earlier stays closed even after it's trimmed from the list.
            val duplicate = msg.proposalId in cur.resolvedRuleProposalIds ||
                cur.activeRuleProposals.any { it.proposalId == msg.proposalId }
            val pendingLimitReached = cur.activeRuleProposals.count { it.approved == null } >= MAX_ACTIVE_PROPOSALS
            if (!isEligibleVoter(msg.proposedByPeerId, cur) || pendingLimitReached || duplicate) {
                return@update cur
            }
            val proposerName = cur.connectedPeers[msg.proposedByPeerId]
                ?: if (msg.proposedByPeerId == localPeerId) profile.displayName else "Player"
            val item = ActiveRuleProposal(
                proposalId = msg.proposalId,
                key = msg.key,
                value = msg.value,
                proposedByPeerId = msg.proposedByPeerId,
                proposedByName = proposerName,
                matchId = effectiveMatchId,
                digestHex = digestHex
            )
            // Resolved proposals stay for duplicate detection, but only the most recent of them.
            val kept = (cur.activeRuleProposals + item).let { all ->
                val resolved = all.filter { it.approved != null }
                val dropCount = (resolved.size - MAX_ACTIVE_PROPOSALS).coerceAtLeast(0)
                val dropped = resolved.take(dropCount).toSet()
                all.filterNot { it in dropped }
            }
            cur.copy(activeRuleProposals = kept)
        }
    }

    /** True when [fromPeerId] is this room's Hub, which passes on other Guests' proposals and votes. */
    private fun isRelayedByHost(fromPeerId: String): Boolean {
        val cur = _roomState.value
        return !cur.isHost && cur.hostPeerId.isNotBlank() && fromPeerId == cur.hostPeerId
    }

    /**
     * On a star table (and across a mixed table's connections) Guests only reach the Hub, so the Hub
     * passes each Guest's proposal or vote on to everyone. Every device then tallies the same votes;
     * a repeat is harmless, since a vote is keyed by its voter.
     */
    private fun relayFromGuest(fromPeerId: String, msg: TableMessage) {
        val cur = _roomState.value
        if (cur.isHost && fromPeerId.isNotBlank() && fromPeerId != localPeerId) transport?.broadcast(msg)
    }

    private fun applyProposalVote(msg: TableMessage.HouseRuleVote, requireMatchingDigest: Boolean = false) {
        // Vote insertion and resolution are one atomic state transition (retried on conflict), so
        // concurrent votes are never lost; approval fires only for the transition that resolved it.
        var approvedNow: ActiveRuleProposal? = null
        _roomState.update { cur ->
            approvedNow = null
            // One roster for the voter check, the majority and the count, even if a Seat changes hands meanwhile.
            val seats = activeSeats
            if (!isEligibleVoter(msg.voterPeerId, cur, seats)) return@update cur
            val existing = cur.activeRuleProposals.firstOrNull { it.proposalId == msg.proposalId }
                ?: return@update cur
            if (existing.approved != null) return@update cur
            val currentMatch = activeMatchId.orEmpty()
            if (currentMatch.isNotEmpty() && existing.matchId.isNotEmpty() && existing.matchId != currentMatch) {
                return@update cur
            }
            if (requireMatchingDigest && (existing.digestHex.isBlank() || msg.proposalDigestHex != existing.digestHex)) {
                return@update cur
            }
            val prevRev = existing.voteRevisions[msg.voterPeerId] ?: 0
            if (prevRev > 0 && msg.revision <= prevRev) return@update cur
            val updatedVotes = existing.votes + (msg.voterPeerId to msg.approve)
            val updatedRevisions = if (msg.revision > 0) {
                existing.voteRevisions + (msg.voterPeerId to msg.revision)
            } else {
                existing.voteRevisions
            }
            val eligibleVoters = if (seats.isNotEmpty()) {
                seats.count { !it.isAi && !it.sittingOut }.coerceAtLeast(1)
            } else {
                cur.connectedPeers.keys.size.coerceAtLeast(1)
            }
            val majority = (eligibleVoters / 2) + 1
            // Votes belong to the current Seat assignment: a Player who moved on or whose Seat was handed
            // to someone else no longer counts, so one Seat never casts two votes.
            val countedVotes = updatedVotes.filterKeys { isEligibleVoter(it, cur, seats) }
            val yesCount = countedVotes.values.count { it }
            val noCount = countedVotes.values.count { !it }
            val resolved: Boolean? = when {
                yesCount >= majority -> true
                noCount >= majority -> false
                else -> null
            }
            val nextResolvedIds = if (resolved != null) {
                val updated = cur.resolvedRuleProposalIds + existing.proposalId
                if (updated.size > MAX_RESOLVED_PROPOSAL_IDS) {
                    updated.drop(updated.size - MAX_RESOLVED_PROPOSAL_IDS).toSet()
                } else {
                    updated
                }
            } else {
                cur.resolvedRuleProposalIds
            }
            if (resolved == true) approvedNow = existing
            val nextProposal = existing.copy(
                votes = updatedVotes,
                approved = resolved,
                voteRevisions = updatedRevisions
            )
            cur.copy(
                activeRuleProposals = cur.activeRuleProposals.map {
                    if (it.proposalId == msg.proposalId) nextProposal else it
                },
                resolvedRuleProposalIds = nextResolvedIds
            )
        }
        approvedNow?.let { onRuleProposalApproved(it.matchId, it.key, it.value) }
    }

    private fun generateRoomCode(): String =
        (1..6).map { roomChars[rng.nextInt(roomChars.length)] }.joinToString("")

    companion object {
        const val DEFAULT_TAKEOVER_GRACE_MS = 60_000L

        /** Stands for a Host whose name hasn't reached this device yet. */
        const val UNNAMED_HOST = "Host"

        const val HOST_AWAY_MID_MATCH = "The host disconnected. The match continues when they're back."
        private const val ELECTION_SETTLE_MS = 5_000L
        private const val MAX_HOST_TERM_JUMP = 1024
        private const val HANDOVER_ANSWER_MS = 15_000L
        /** One daemon thread for every coordinator's takeover timers. */
        private val takeoverTimer: java.util.concurrent.ScheduledExecutorService by lazy {
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "seat-takeover-timer").apply { isDaemon = true }
            }
        }
        private const val MAX_PEERS_OR_SPECTATORS = 64
        private const val MAX_ACTIVE_PROPOSALS = 32
        private const val MAX_EARLY_VOTES = 64
        private const val MAX_EARLY_VOTES_PER_VOTER = 8
        private const val MAX_RESOLVED_PROPOSAL_IDS = 256
    }
}
