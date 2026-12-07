package com.cardgames.app.network

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.model.*
import com.cardgames.core.protocol.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom
import java.util.UUID

enum class TransportChannelKind(val label: String) {
    INTERNET_WEBRTC("Internet P2P (Encrypted Relay)"),
    LOCAL_LAN("Same Wi-Fi (LAN)"),
    OFFLINE_NEARBY("Offline Proximity (Nearby)"),
    USB_DIRECT("Direct USB Cable"),
    LOCAL_WEB_HOST("Local Wi-Fi Browser Host"),
    SMS_MMS_RCS("SMS / Messenger Turn Sync"),
    UHF_RADIO("Audio / Phone-Call Modem")
}

/** Tracks an in-flight Drop-In between-deal house-rule proposal and peer votes (Issue #55). */
data class ActiveRuleProposal(
    val proposalId: String,
    val key: String,
    val value: String,
    val proposedByPeerId: String,
    val proposedByName: String,
    val votes: Map<String, Boolean> = emptyMap(),
    val approved: Boolean? = null
)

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
    val disconnectedPeerIds: Set<String> = emptySet(),
    val botHeldSeats: Set<Int> = emptySet(),
    val activeRuleProposals: List<ActiveRuleProposal> = emptyList(),
    val syncedRulesetCode: String? = null,
    val previewPresetId: String? = null,
    val previewSeatCount: Int? = null,
    val statusMessage: String = "Offline / Local",
    val lastError: String? = null,
    val inviteUri: String? = null
)

/**
 * Unified P2P coordinator bridging [CardTableSession] + [WireCodec] with [LanSocketTransport],
 * [NearbyConnectionsTransport], [RemoteRelayTransport], or [InMemoryTransportHub]
 * (Issues #15, #25, #54, #55, #58, #59, #60).
 */
class MultiplayerSessionCoordinator(
    profile: PlayerProfile,
    private var transport: PeerTransport? = null,
    var onLobbySynced: (TableMessage.LobbySync) -> Unit = {},
    var onRemoteSeatMove: (matchId: String, seatIndex: Int, encodedAction: String) -> Unit = { _, _, _ -> },
    var onRulesPreviewReceived: (TableMessage.LobbyRulesPreview) -> Unit = {},
    var onResyncRequested: (fromPeerId: String, msg: TableMessage.ResyncRequest) -> Unit = { _, _ -> },
    var onResyncStateReceived: (TableMessage.ResyncState) -> Unit = {},
    var onBotTakeoverReceived: (TableMessage.SeatBotTakeover) -> Unit = {},
    var onRuleProposalApproved: (key: String, value: String) -> Unit = { _, _ -> },
    var onAutoResyncNeeded: (matchId: String) -> Unit = {},
    var onHostMigrated: (newHostPeerId: String, term: Int) -> Unit = { _, _ -> }
) {
    @Volatile
    var profile: PlayerProfile = profile
        private set

    val localPeerId: String
        get() = profile.publicKeyHex

    private val _roomState = MutableStateFlow(MultiplayerRoomState())
    val roomState: StateFlow<MultiplayerRoomState> = _roomState.asStateFlow()

    var tableSession: CardTableSession? = null
        private set

    private var activeMatchId: String? = null
    private var activeSeats: List<Seat> = emptyList()
    private var moveSeqCounter = 0
    private val roomChars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val rng = SecureRandom()

    init {
        transport?.let { attachTransport(it, _roomState.value.transportKind) }
    }

    /** Updates the active local identity (e.g., rename, key rotation, or full local data wipe). */
    fun updateProfile(newProfile: PlayerProfile, resetSession: Boolean = false) {
        profile = newProfile
        if (resetSession) {
            leaveRoom()
        } else {
            val cur = _roomState.value
            if (cur.isActive && localPeerId in cur.connectedPeers) {
                _roomState.value = cur.copy(connectedPeers = cur.connectedPeers + (localPeerId to newProfile.displayName))
            }
        }
    }

    fun attachTransport(newTransport: PeerTransport, kind: TransportChannelKind) {
        transport = newTransport
        // Construct CardTableSession first, then register our multiplexer listener so both receive every message.
        tableSession = CardTableSession(profile = profile, transport = newTransport)
        newTransport.setMessageListener { fromPeerId, msg -> handleIncoming(fromPeerId, msg) }
        newTransport.setConnectionLifecycleListener(
            onPeerDisconnected = { droppedPeerId -> handleTransportPeerDisconnected(droppedPeerId) },
            onReconnected = { handleTransportReconnected() }
        )
        _roomState.value = _roomState.value.copy(transportKind = kind)
    }

    /**
     * Deterministically elects the backup Host when the active Host drops mid-match:
     * chooses the lowest [Seat.seatIndex] non-AI human seat that is still connected.
     * Falls back to lexicographically lowest connected peer ID if seat roster is not yet finalized.
     */
    fun electBackupHost(
        seats: List<Seat>,
        disconnectedPeerIds: Set<String>,
        oldHostPeerId: String
    ): String? {
        val candidateFromSeats = seats
            .filter { !it.isAi && !it.sittingOut && it.peerId != oldHostPeerId && it.peerId !in disconnectedPeerIds }
            .minByOrNull { it.seatIndex }
            ?.peerId
        if (candidateFromSeats != null) return candidateFromSeats
        return _roomState.value.connectedPeers.keys
            .filter { it != oldHostPeerId && it !in disconnectedPeerIds }
            .minOrNull()
    }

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
        val fullInvite = InviteLinkCodec.encode(
            InviteLinkPayload(roomCode = code, presetId = preset.id, rulesetCode = shareCode)
        )
        val qrSafeInvite = if (fullInvite.encodeToByteArray().size <= QrCodeMatrix.MAX_BYTE_CAPACITY) {
            fullInvite
        } else {
            InviteLinkCodec.encode(InviteLinkPayload(roomCode = code, presetId = preset.id))
        }
        transport?.setMessageListener { fromPeerId, msg -> handleIncoming(fromPeerId, msg) }
        val existingPeers = _roomState.value.connectedPeers.takeIf { _roomState.value.isActive }
            ?: mapOf(localPeerId to profile.displayName)
        val existingSpectators = if (_roomState.value.isActive) _roomState.value.spectators else emptyList()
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
        asSpectator: Boolean = false
    ) {
        val clean = roomCode.trim().uppercase()
        transport?.setMessageListener { fromPeerId, msg -> handleIncoming(fromPeerId, msg) }
        val peers = linkedMapOf<String, String>()
        if (!asSpectator) {
            peers[localPeerId] = profile.displayName
        }
        if (!hostPeerId.isNullOrBlank() && hostPeerId != localPeerId) {
            peers[hostPeerId] = "Host"
        }
        val localSpectators = if (asSpectator) listOf(Spectator(localPeerId, profile.displayName)) else emptyList()
        _roomState.value = MultiplayerRoomState(
            isActive = true,
            isHost = false,
            isSpectator = asSpectator,
            hostPeerId = hostPeerId.orEmpty(),
            hostTerm = 0,
            roomCode = clean,
            transportKind = transportKind,
            connectedPeers = peers,
            spectators = localSpectators,
            statusMessage = if (asSpectator) {
                "Spectating Room $clean via ${transportKind.label}"
            } else {
                "Connected to Room $clean via ${transportKind.label}"
            }
        )
        val hello = TableMessage.PeerHello(
            roomCode = clean,
            peerId = localPeerId,
            displayName = profile.displayName,
            isSpectator = asSpectator
        )
        if (!hostPeerId.isNullOrBlank()) {
            transport?.sendToPeer(hostPeerId, hello)
        } else {
            transport?.broadcast(hello)
        }
    }

    /** Interactive pre-game lobby ready check & optional guest seat claiming (Issue #60). */
    fun setLocalReady(ready: Boolean, claimedSeatIndex: Int = -1) {
        val cur = _roomState.value
        if (!cur.isActive || cur.isSpectator) return
        val nextReady = if (ready) cur.readyPeers + localPeerId else cur.readyPeers - localPeerId
        val nextClaimed = cur.claimedSeats.toMutableMap().apply {
            if (claimedSeatIndex >= 0) {
                entries.removeAll { it.value == localPeerId }
                put(claimedSeatIndex, localPeerId)
            }
        }
        _roomState.value = cur.copy(readyPeers = nextReady, claimedSeats = nextClaimed)
        transport?.broadcast(
            TableMessage.PeerReady(
                roomCode = cur.roomCode,
                peerId = localPeerId,
                ready = ready,
                claimedSeatIndex = claimedSeatIndex
            )
        )
    }

    /** Broadcasts host preset/ruleset changes to pre-game lobby guests or post-match Switch Game flow (#58, #60). */
    fun broadcastRulesPreview(presetId: String, ruleset: Ruleset, seatCount: Int) {
        val cur = _roomState.value
        if (!cur.isActive || !cur.isHost) return
        val code = RulesetCodec.toShareCode(ruleset)
        _roomState.value = cur.copy(
            syncedRulesetCode = code,
            previewPresetId = presetId,
            previewSeatCount = seatCount
        )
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
        spectators: List<Spectator> = _roomState.value.spectators,
        initialDealSeed: Long = 0L
    ) {
        activeMatchId = matchId
        activeSeats = seats
        val fairPlay = preset.fairPlayForSeatCount(seats.size)
        val shareCode = RulesetCodec.toShareCode(ruleset)
        val session = tableSession
        if (session != null) {
            session.hostSetupLobby(
                matchId = matchId,
                ruleset = ruleset,
                playTempo = preset.playTempo,
                seats = seats,
                spectators = spectators,
                initialDealSeed = initialDealSeed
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
                    spectators = spectators,
                    initialDealSeed = initialDealSeed
                )
            )
        }
        _roomState.value = _roomState.value.copy(
            hostPeerId = localPeerId,
            fairPlayMode = fairPlay,
            syncedRulesetCode = shareCode,
            spectators = spectators,
            previewPresetId = preset.id,
            previewSeatCount = seats.size,
            botHeldSeats = emptySet(),
            disconnectedPeerIds = emptySet(),
            statusMessage = "Match synced (${seats.size} seats • ${fairPlay.shortBadge})"
        )
    }

    /** Records active match metadata so mid-match sync-method handoffs can immediately resync peers. */
    fun updateActiveMatchContext(matchId: String, seats: List<Seat>) {
        activeMatchId = matchId
        activeSeats = seats
    }

    /**
     * Switches the active live [PeerTransport] mid-match without clearing game state, seats, or
     * room membership, then broadcasts [initialResync] if provided (e.g., when migrating host/channel).
     */
    fun switchLiveTransport(
        newTransport: PeerTransport,
        kind: TransportChannelKind,
        isHost: Boolean,
        roomCode: String = _roomState.value.roomCode.ifBlank { generateRoomCode() },
        statusMessage: String = "Switched sync to ${kind.label}",
        initialResync: TableMessage.ResyncState? = null
    ) {
        attachTransport(newTransport, kind)
        val cur = _roomState.value
        _roomState.value = cur.copy(
            isActive = true,
            isHost = isHost,
            hostPeerId = if (isHost) localPeerId else cur.hostPeerId,
            roomCode = roomCode,
            transportKind = kind,
            statusMessage = statusMessage,
            lastError = null
        )
        if (initialResync != null) {
            transport?.broadcast(initialResync)
        }
    }

    fun broadcastMove(matchId: String, seatIndex: Int, encodedAction: String) {
        moveSeqCounter++
        transport?.broadcast(
            TableMessage.SeatMove(
                matchId = matchId,
                sequenceNumber = moveSeqCounter,
                seatIndex = seatIndex,
                encodedAction = encodedAction
            )
        )
    }

    /** Proposes a between-deal Drop-In house-rule change and broadcasts it to all peers (Issue #55). */
    fun proposeHouseRule(key: String, value: String): String {
        val proposalId = "prop-${UUID.randomUUID().toString().take(8)}"
        val msg = TableMessage.HouseRuleProposal(
            proposalId = proposalId,
            key = key,
            value = value,
            proposedByPeerId = localPeerId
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
        val voteMsg = TableMessage.HouseRuleVote(
            proposalId = proposalId,
            voterPeerId = localPeerId,
            approve = approve
        )
        applyProposalVote(voteMsg)
        transport?.broadcast(voteMsg)
    }

    /** Requests deterministic state resync from the host after reconnecting mid-game (Issue #59). */
    fun requestResync(matchId: String) {
        val msg = TableMessage.ResyncRequest(
            matchId = matchId,
            peerId = localPeerId,
            displayName = profile.displayName
        )
        transport?.broadcast(msg)
    }

    /** Host sends deterministic [TableMessage.ResyncState] to a reconnecting peer (Issue #59). */
    fun sendResyncState(targetPeerId: String, state: TableMessage.ResyncState) {
        transport?.sendToPeer(targetPeerId, state)
    }

    /** Host broadcasts [TableMessage.ResyncState] to all connected peers (e.g., after transport switch). */
    fun broadcastResyncState(state: TableMessage.ResyncState) {
        transport?.broadcast(state)
    }

    /** Marks a peer as disconnected and optionally notifies the table of temporary bot seat hold (Issue #59). */
    fun markPeerDisconnected(peerId: String, seatIndex: Int? = null, matchId: String? = null) {
        val cur = _roomState.value
        val nextDisc = cur.disconnectedPeerIds + peerId
        val nextHeld = if (seatIndex != null) cur.botHeldSeats + seatIndex else cur.botHeldSeats
        _roomState.value = cur.copy(
            disconnectedPeerIds = nextDisc,
            botHeldSeats = nextHeld,
            statusMessage = "${cur.connectedPeers[peerId] ?: "Player"} disconnected — Bot holding seat"
        )
        if (seatIndex != null && matchId != null) {
            broadcastBotTakeover(matchId, seatIndex, botHolding = true)
        }
    }

    /** Broadcasts AFK / disconnect temporary bot takeover status for a seat (Issues #54, #59). */
    fun broadcastBotTakeover(matchId: String, seatIndex: Int, botHolding: Boolean) {
        val cur = _roomState.value
        val nextHeld = if (botHolding) cur.botHeldSeats + seatIndex else cur.botHeldSeats - seatIndex
        _roomState.value = cur.copy(botHeldSeats = nextHeld)
        transport?.broadcast(
            TableMessage.SeatBotTakeover(
                matchId = matchId,
                seatIndex = seatIndex,
                botHolding = botHolding
            )
        )
    }

    fun reportError(message: String) {
        _roomState.value = _roomState.value.copy(lastError = message, statusMessage = message)
    }

    fun leaveRoom() {
        tableSession = null
        transport = null
        activeMatchId = null
        activeSeats = emptyList()
        moveSeqCounter = 0
        _roomState.value = MultiplayerRoomState()
    }

    private fun handleTransportPeerDisconnected(droppedPeerId: String) {
        val cur = _roomState.value
        if (!cur.isActive || droppedPeerId == localPeerId) return

        val droppedSeatIndex = activeSeats.firstOrNull { !it.isAi && it.peerId == droppedPeerId }?.seatIndex
        val nextDisc = cur.disconnectedPeerIds + droppedPeerId
        val nextHeld = if (droppedSeatIndex != null) cur.botHeldSeats + droppedSeatIndex else cur.botHeldSeats
        val matchId = activeMatchId

        val wasHost = cur.hostPeerId.isNotBlank() && droppedPeerId == cur.hostPeerId
        if (wasHost) {
            val electedHost = electBackupHost(activeSeats, nextDisc, oldHostPeerId = droppedPeerId)
            if (electedHost == localPeerId) {
                val newTerm = cur.hostTerm + 1
                val effectiveMatchId = matchId ?: cur.roomCode
                val migration = TableMessage.HostMigration(
                    matchId = effectiveMatchId,
                    newHostPeerId = localPeerId,
                    term = newTerm
                )
                _roomState.value = cur.copy(
                    isHost = true,
                    hostPeerId = localPeerId,
                    hostTerm = newTerm,
                    disconnectedPeerIds = nextDisc,
                    botHeldSeats = nextHeld,
                    statusMessage = "Host disconnected — You assumed Host authority (Term #$newTerm)"
                )
                tableSession?.dispatchMessage(localPeerId, migration)
                transport?.broadcast(migration)
                if (droppedSeatIndex != null && matchId != null) {
                    val takeover = TableMessage.SeatBotTakeover(matchId, droppedSeatIndex, botHolding = true)
                    onBotTakeoverReceived(takeover)
                    transport?.broadcast(takeover)
                }
                onHostMigrated(localPeerId, newTerm)
                return
            }
        }

        _roomState.value = cur.copy(
            disconnectedPeerIds = nextDisc,
            botHeldSeats = nextHeld,
            statusMessage = "${cur.connectedPeers[droppedPeerId] ?: "Player"} disconnected — Bot holding seat"
        )
        if (droppedSeatIndex != null && matchId != null) {
            val takeover = TableMessage.SeatBotTakeover(matchId, droppedSeatIndex, botHolding = true)
            onBotTakeoverReceived(takeover)
            if (cur.isHost) {
                transport?.broadcast(takeover)
            }
        }
    }

    private fun handleTransportReconnected() {
        val cur = _roomState.value
        if (!cur.isActive) return
        val matchId = activeMatchId
        if (matchId != null && !cur.isHost) {
            _roomState.value = cur.copy(
                disconnectedPeerIds = cur.disconnectedPeerIds - localPeerId,
                statusMessage = "Reconnected — requesting table state resync..."
            )
            requestResync(matchId)
            onAutoResyncNeeded(matchId)
        } else if (!cur.isHost && cur.roomCode.isNotBlank()) {
            _roomState.value = cur.copy(
                disconnectedPeerIds = cur.disconnectedPeerIds - localPeerId,
                statusMessage = "Reconnected to Room ${cur.roomCode}"
            )
            transport?.broadcast(
                TableMessage.PeerHello(
                    roomCode = cur.roomCode,
                    peerId = localPeerId,
                    displayName = profile.displayName,
                    isSpectator = cur.isSpectator
                )
            )
        }
    }

    private fun handleIncoming(fromPeerId: String, msg: TableMessage) {
        tableSession?.dispatchMessage(fromPeerId, msg)
        val cur = _roomState.value
        when (msg) {
            is TableMessage.PeerHello -> {
                if (fromPeerId.isNotBlank() && msg.peerId != fromPeerId) return
                val cleanName = BotIdentityCatalog.sanitizeHumanName(msg.displayName, fallback = "Player")
                if (msg.isSpectator) {
                    if (cur.spectators.none { it.peerId == msg.peerId } && cur.spectators.size >= MAX_PEERS_OR_SPECTATORS) return
                    val updatedSpecs = (cur.spectators.filterNot { it.peerId == msg.peerId } +
                        Spectator(msg.peerId, cleanName))
                    _roomState.value = cur.copy(
                        spectators = updatedSpecs,
                        statusMessage = "$cleanName is spectating Room ${cur.roomCode}"
                    )
                } else {
                    if (!cur.connectedPeers.containsKey(msg.peerId) && cur.connectedPeers.size >= MAX_PEERS_OR_SPECTATORS) return
                    val updated = cur.connectedPeers + (msg.peerId to cleanName)
                    _roomState.value = cur.copy(
                        connectedPeers = updated,
                        disconnectedPeerIds = cur.disconnectedPeerIds - msg.peerId,
                        statusMessage = "$cleanName joined Room ${cur.roomCode} (${updated.size} peers)"
                    )
                }
                // Host automatically sends current rules preview to newly joined peers (#60)
                if (cur.isHost && cur.previewPresetId != null && cur.syncedRulesetCode != null) {
                    transport?.sendToPeer(
                        msg.peerId,
                        TableMessage.LobbyRulesPreview(
                            roomCode = cur.roomCode,
                            presetId = cur.previewPresetId,
                            rulesetCode = cur.syncedRulesetCode,
                            seatCount = cur.previewSeatCount ?: 4
                        )
                    )
                }
            }
            is TableMessage.PeerReady -> {
                // Prevent a remote peer from forging another player's ready status or stealing their seat claim
                if (fromPeerId.isNotBlank() && msg.peerId != fromPeerId) return
                val nextReady = if (msg.ready) cur.readyPeers + msg.peerId else cur.readyPeers - msg.peerId
                val nextClaimed = cur.claimedSeats.toMutableMap().apply {
                    if (msg.claimedSeatIndex >= 0) {
                        entries.removeAll { it.value == msg.peerId }
                        put(msg.claimedSeatIndex, msg.peerId)
                    }
                }
                _roomState.value = cur.copy(readyPeers = nextReady, claimedSeats = nextClaimed)
            }
            is TableMessage.LobbyRulesPreview -> {
                if (cur.hostPeerId.isNotBlank() && fromPeerId.isNotBlank() && fromPeerId != cur.hostPeerId) return
                _roomState.value = cur.copy(
                    syncedRulesetCode = msg.rulesetCode,
                    previewPresetId = msg.presetId,
                    previewSeatCount = msg.seatCount,
                    statusMessage = "Host selected ${msg.presetId} (${msg.seatCount} seats)"
                )
                onRulesPreviewReceived(msg)
            }
            is TableMessage.LobbySync -> {
                // Once a host is established, reject spoofed LobbySync messages from non-host peers
                if (cur.hostPeerId.isNotBlank() && fromPeerId.isNotBlank() && fromPeerId != cur.hostPeerId) return
                activeMatchId = msg.matchId
                activeSeats = msg.seats
                val peerNames = msg.seats.filter { !it.isAi }.associate { it.peerId to it.displayName }
                val amSpectator = msg.spectators.any { it.peerId == localPeerId } ||
                    (cur.isSpectator && msg.seats.none { it.peerId == localPeerId })
                _roomState.value = cur.copy(
                    hostPeerId = msg.hostPeerId,
                    isHost = msg.hostPeerId == localPeerId,
                    isSpectator = amSpectator,
                    fairPlayMode = msg.fairPlayMode,
                    syncedRulesetCode = msg.rulesetCode,
                    connectedPeers = cur.connectedPeers + peerNames,
                    spectators = msg.spectators,
                    botHeldSeats = emptySet(),
                    disconnectedPeerIds = emptySet(),
                    statusMessage = "Host started Match (${msg.seats.size} seats • ${msg.fairPlayMode.shortBadge})"
                )
                onLobbySynced(msg)
            }
            is TableMessage.SeatMove -> {
                if (activeMatchId != null && msg.matchId != activeMatchId) return
                val targetSeat = activeSeats.firstOrNull { it.seatIndex == msg.seatIndex }
                if (targetSeat != null && fromPeerId.isNotBlank()) {
                    val isSeatOwner = !targetSeat.isAi && targetSeat.peerId == fromPeerId
                    val isHostActingForManagedSeat = cur.hostPeerId.isNotBlank() &&
                        fromPeerId == cur.hostPeerId &&
                        (targetSeat.isAi || msg.seatIndex in cur.botHeldSeats ||
                            targetSeat.peerId.isBlank() || targetSeat.peerId.startsWith("web-seat-"))
                    if (!isSeatOwner && !isHostActingForManagedSeat) {
                        // Reject unauthorized move spoofing another player's seat
                        return
                    }
                }
                onRemoteSeatMove(msg.matchId, msg.seatIndex, msg.encodedAction)
            }
            is TableMessage.HouseRuleProposal -> {
                if (fromPeerId.isNotBlank() && msg.proposedByPeerId != fromPeerId) return
                registerProposal(msg)
            }
            is TableMessage.HouseRuleVote -> {
                if (fromPeerId.isNotBlank() && msg.voterPeerId != fromPeerId) return
                applyProposalVote(msg)
            }
            is TableMessage.ResyncRequest -> {
                if (fromPeerId.isNotBlank() && msg.peerId != fromPeerId) return
                val cleanName = BotIdentityCatalog.sanitizeHumanName(msg.displayName, fallback = "Player")
                _roomState.value = cur.copy(
                    connectedPeers = cur.connectedPeers + (msg.peerId to cleanName),
                    disconnectedPeerIds = cur.disconnectedPeerIds - msg.peerId,
                    statusMessage = "$cleanName reconnected — syncing table"
                )
                onResyncRequested(fromPeerId, msg)
            }
            is TableMessage.ResyncState -> {
                if (cur.hostPeerId.isNotBlank() && fromPeerId.isNotBlank() && fromPeerId != cur.hostPeerId) return
                activeMatchId = msg.matchId
                activeSeats = msg.seats
                val peerNames = msg.seats.filter { !it.isAi }.associate { it.peerId to it.displayName }
                _roomState.value = cur.copy(
                    connectedPeers = cur.connectedPeers + peerNames,
                    spectators = msg.spectators,
                    botHeldSeats = msg.botHeldSeats,
                    disconnectedPeerIds = cur.disconnectedPeerIds - localPeerId,
                    syncedRulesetCode = msg.rulesetCode,
                    statusMessage = "Resynced Deal #${msg.dealNumber} (${msg.actionHistory.size} actions)"
                )
                onResyncStateReceived(msg)
            }
            is TableMessage.SeatBotTakeover -> {
                if (cur.hostPeerId.isNotBlank() && fromPeerId.isNotBlank() && fromPeerId != cur.hostPeerId) return
                val nextHeld = if (msg.botHolding) cur.botHeldSeats + msg.seatIndex else cur.botHeldSeats - msg.seatIndex
                _roomState.value = cur.copy(botHeldSeats = nextHeld)
                onBotTakeoverReceived(msg)
            }
            is TableMessage.HostMigration -> {
                if (msg.term <= cur.hostTerm) return
                if (activeMatchId != null && msg.matchId != activeMatchId) return
                val targetIsEligibleSeat = activeSeats.isEmpty() ||
                    activeSeats.any { !it.isAi && !it.sittingOut && it.peerId == msg.newHostPeerId }
                if (!targetIsEligibleSeat) return

                val livePeers = transport?.connectedPeerIds()
                val currentHostAlive = cur.hostPeerId.isNotBlank() &&
                    cur.hostPeerId !in cur.disconnectedPeerIds &&
                    (cur.hostPeerId == localPeerId || livePeers == null || cur.hostPeerId in livePeers)
                val isVoluntaryHandoff = cur.hostPeerId.isNotBlank() && fromPeerId == cur.hostPeerId
                val expectedSuccessor = if (cur.hostPeerId.isNotBlank()) {
                    electBackupHost(activeSeats, cur.disconnectedPeerIds + cur.hostPeerId, oldHostPeerId = cur.hostPeerId)
                } else {
                    msg.newHostPeerId
                }
                val isAuthorizedFailover = !currentHostAlive &&
                    (fromPeerId.isBlank() || fromPeerId == msg.newHostPeerId) &&
                    (expectedSuccessor == null || expectedSuccessor == msg.newHostPeerId)

                if (isVoluntaryHandoff || isAuthorizedFailover) {
                    val newHostName = cur.connectedPeers[msg.newHostPeerId] ?: msg.newHostPeerId.take(8)
                    val amNewHost = msg.newHostPeerId == localPeerId
                    _roomState.value = cur.copy(
                        isHost = amNewHost,
                        hostPeerId = msg.newHostPeerId,
                        hostTerm = msg.term,
                        statusMessage = if (amNewHost) {
                            "You are now the Table Host (Term #${msg.term})"
                        } else {
                            "Host migrated to $newHostName (Term #${msg.term})"
                        }
                    )
                    onHostMigrated(msg.newHostPeerId, msg.term)
                }
            }
            else -> Unit
        }
    }

    private fun isEligibleVoter(peerId: String, cur: MultiplayerRoomState): Boolean {
        if (peerId.isBlank()) return false
        if (cur.spectators.any { it.peerId == peerId }) return false
        if (activeSeats.isNotEmpty()) {
            return activeSeats.any { !it.isAi && !it.sittingOut && it.peerId == peerId }
        }
        return peerId == localPeerId || peerId in cur.connectedPeers
    }

    private fun registerProposal(msg: TableMessage.HouseRuleProposal) {
        val cur = _roomState.value
        if (!isEligibleVoter(msg.proposedByPeerId, cur)) return
        if (cur.activeRuleProposals.size >= MAX_ACTIVE_PROPOSALS) return
        if (cur.activeRuleProposals.any { it.proposalId == msg.proposalId }) return
        val proposerName = cur.connectedPeers[msg.proposedByPeerId]
            ?: if (msg.proposedByPeerId == localPeerId) profile.displayName else "Player"
        val item = ActiveRuleProposal(
            proposalId = msg.proposalId,
            key = msg.key,
            value = msg.value,
            proposedByPeerId = msg.proposedByPeerId,
            proposedByName = proposerName
        )
        _roomState.value = cur.copy(activeRuleProposals = cur.activeRuleProposals + item)
    }

    private fun applyProposalVote(msg: TableMessage.HouseRuleVote) {
        val cur = _roomState.value
        if (!isEligibleVoter(msg.voterPeerId, cur)) return
        val existing = cur.activeRuleProposals.firstOrNull { it.proposalId == msg.proposalId } ?: return
        if (existing.approved != null) return
        val updatedVotes = existing.votes + (msg.voterPeerId to msg.approve)
        val eligibleVoters = if (activeSeats.isNotEmpty()) {
            activeSeats.count { !it.isAi && !it.sittingOut }.coerceAtLeast(1)
        } else {
            cur.connectedPeers.keys.size.coerceAtLeast(1)
        }
        val majority = (eligibleVoters / 2) + 1
        val yesCount = updatedVotes.values.count { it }
        val noCount = updatedVotes.values.count { !it }
        val resolved: Boolean? = when {
            yesCount >= majority -> true
            noCount >= majority -> false
            else -> null
        }
        val nextProposal = existing.copy(votes = updatedVotes, approved = resolved)
        _roomState.value = cur.copy(
            activeRuleProposals = cur.activeRuleProposals.map {
                if (it.proposalId == msg.proposalId) nextProposal else it
            }
        )
        if (resolved == true) {
            onRuleProposalApproved(existing.key, existing.value)
        }
    }

    private fun generateRoomCode(): String =
        (1..6).map { roomChars[rng.nextInt(roomChars.length)] }.joinToString("")

    companion object {
        private const val MAX_PEERS_OR_SPECTATORS = 64
        private const val MAX_ACTIVE_PROPOSALS = 32
    }
}
