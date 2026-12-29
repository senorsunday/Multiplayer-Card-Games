package com.cardgames.core.protocol

import com.cardgames.core.platform.Synchronized
import com.cardgames.core.platform.shuffledWith
import com.cardgames.core.platform.SecureRandom
import com.cardgames.core.platform.BigInteger
import com.cardgames.core.crypto.*
import com.cardgames.core.engine.DealScoreEntry
import com.cardgames.core.model.*
import com.cardgames.core.table.QuickCallout

/**
 * Abstract P2P transport seam.
 * Concrete Android adapters (Nearby Connections, LAN NSD+TCP, WebRTC DataChannels)
 * and the in-memory test harness implement this interface.
 */
interface PeerTransport {
    val localPeerId: String
    fun sendToPeer(targetPeerId: String, message: TableMessage)
    fun broadcast(message: TableMessage)
    fun setMessageListener(listener: (fromPeerId: String, message: TableMessage) -> Unit)
    fun connectedPeerIds(): Set<String>
    fun setConnectionLifecycleListener(
        onPeerDisconnected: (peerId: String) -> Unit = {},
        onReconnected: () -> Unit = {}
    ) = Unit

    /** True when a guest on this transport reaches only the Host, so no guest can take the room over. */
    val guestsReachOnlyHost: Boolean get() = false

    /** Every peer known to be in the room, including one whose secure channel isn't ready yet. */
    fun roomMemberIds(): Set<String> = connectedPeerIds()

    /**
     * Asked by whoever receives a disconnect, just before acting on it: false when [peerId] is back
     * already. A transport that answers false reports the peer again if it leaves again.
     */
    fun confirmDeparture(peerId: String): Boolean = true
}

sealed class TableMessage {
    data class LobbySync(
        val matchId: String,
        val hostPeerId: String,
        val rulesetCode: String,
        val playTempo: PlayTempo,
        val fairPlayMode: FairPlayMode,
        val seats: List<Seat>,
        val spectators: List<Spectator>,
        val initialDealSeed: Long = 0L
    ) : TableMessage()

    // Private Shuffling (full-mesh 2..10 turn-based)
    data class ShufflePass(val dealId: String, val stepIndex: Int, val deckHex: List<String>) : TableMessage()
    data class LockSlotsPass(val dealId: String, val stepIndex: Int, val lockedHex: List<String>) : TableMessage()
    data class PrivateSlotKeyShare(val dealId: String, val slotId: Int, val keyHex: String) : TableMessage()
    data class PublicSlotKeyReveal(val dealId: String, val slotId: Int, val keyHex: String) : TableMessage()
    data class PassCardKeyShare(val dealId: String, val slotId: Int, val recipientPeerId: String, val keyHex: String) : TableMessage()
    data class ResignUndrawnKeys(val dealId: String, val keysHex: Map<Int, String>) : TableMessage()

    // Commit-Reveal
    data class CommitBroadcast(val commit: SignedCommit) : TableMessage()
    data class RevealBroadcast(val reveal: SignedReveal) : TableMessage()

    // Host-Dealt (star-relayed Real-Time or >10 peers)
    data class HostCommitBroadcast(val commitment: HostDealCommitment) : TableMessage()
    data class HostPrivateHandGrant(val dealId: String, val targetPeerId: String, val slotToCardId: Map<Int, Int>) : TableMessage()
    data class HostPublicCardReveal(val dealId: String, val slotId: Int, val cardId: Int) : TableMessage()
    data class HostAuditBroadcast(val auditReveal: HostDealAuditReveal) : TableMessage()
    data class RaceClaimMessage(val claim: RaceClaim) : TableMessage()
    data class RaceVerdictBroadcast(val verdict: RaceVerdict) : TableMessage()

    // Drop-In Between-Deal House-Rule proposal & voting
    data class HouseRuleProposal(
        val proposalId: String,
        val key: String,
        val value: String,
        val proposedByPeerId: String,
        val signatureHex: String = "",
        val matchId: String = ""
    ) : TableMessage()

    data class HouseRuleVote(
        val proposalId: String,
        val voterPeerId: String,
        val approve: Boolean,
        val signatureHex: String = "",
        val proposalDigestHex: String = "",
        val revision: Int = 0
    ) : TableMessage()

    // Live Lobby Presence & Deterministic Seat Moves (Issues #15, #55, #59, #60)
    data class PeerHello(
        val roomCode: String,
        val peerId: String,
        val displayName: String,
        val isSpectator: Boolean = false,
        /** Whether this device signs its house-rule ballots. Browsers and TVs don't. */
        val signsBallots: Boolean = true,
        /** A browser guest: it can play at the table but can't host the room. */
        val isBrowserGuest: Boolean = false
    ) : TableMessage()

    data class SeatMove(
        val matchId: String,
        val sequenceNumber: Int,
        val seatIndex: Int,
        val encodedAction: String
    ) : TableMessage()

    /** Pre-game lobby ready-check & optional guest seat claim (Issue #60). */
    data class PeerReady(
        val roomCode: String,
        val peerId: String,
        val ready: Boolean,
        val claimedSeatIndex: Int = -1
    ) : TableMessage()

    /** Live pre-game / post-match host ruleset & preset broadcast (Issues #58, #60). */
    data class LobbyRulesPreview(
        val roomCode: String,
        val presetId: String,
        val rulesetCode: String,
        val seatCount: Int
    ) : TableMessage()

    /** Mid-game reconnect request from a returning peer (Issue #59). */
    data class ResyncRequest(
        val matchId: String,
        val peerId: String,
        val displayName: String
    ) : TableMessage()

    /** Deterministic deal state snapshot sent by host to a reconnecting peer (Issue #59). */
    data class ResyncState(
        val matchId: String,
        val presetId: String,
        val rulesetCode: String,
        val dealNumber: Int,
        val dealSeed: Long,
        val actionHistory: List<String>,
        val cumulativeScores: Map<Int, Int>,
        val seats: List<Seat>,
        val spectators: List<Spectator>,
        val botHeldSeats: Set<Int> = emptySet(),
        val dealScoreLedger: List<DealScoreEntry> = emptyList(),
        /** Spades sandbags each team carried into this deal; the replay re-adds the deal's own. */
        val spadesBagsByTeam: Map<Int, Int> = emptyMap(),
        /** Play-Chip loans owed at the start of this deal; the replay re-adds the deal's own. */
        val loans: com.cardgames.core.storage.LoanBalances = com.cardgames.core.storage.LoanBalances(),
        /** Cumulative scores at the start of this deal (seatIndex -> score), so replay uses exact pre-deal scores. */
        val dealStartScoresBySeat: Map<Int, Int> = emptyMap(),
        /** Pre-deal Compendium dealer and remaining contract pools so replay restores Seat 1+ dealer deals cleanly. */
        val compendiumState: com.cardgames.core.storage.CompendiumRestoreState? = null,
        /** Lives, levels or pots this deal started from, for presets with their own rules. */
        val gameCarry: String = "",
        /** Matches this table finished before the current one. */
        val matchRound: Int = 0
    ) : TableMessage()

    /** Broadcast when an AFK / disconnected seat is temporarily held or reclaimed from AI (Issues #54, #59). */
    data class SeatBotTakeover(
        val matchId: String,
        val seatIndex: Int,
        val botHolding: Boolean
    ) : TableMessage()

    /**
     * A quick callout from the Player of [seatIndex]. A Guest sends its own to the Hub, which passes it on
     * to everyone else at the table and names the Seat itself. Older versions skip this message.
     */
    data class Callout(val matchId: String, val seatIndex: Int, val callout: QuickCallout) : TableMessage()

    /**
     * The table as one Seat may see it, sent by the Hub to that Seat's Guest after every change
     * ([seatIndex] -1 for a Spectator). It replaces the deal seed and move history, so a Guest can't
     * rebuild other Players' hands. [position] is how many moves this Deal has had, for [SeatMove]'s
     * sequence number. [view] is [SeatViewCodec]'s encoding.
     */
    class SeatView(
        val matchId: String,
        val seatIndex: Int,
        val dealNumber: Int,
        val position: Int,
        val view: ByteArray
    ) : TableMessage() {
        override fun equals(other: Any?): Boolean = other is SeatView && matchId == other.matchId &&
            seatIndex == other.seatIndex && dealNumber == other.dealNumber && position == other.position &&
            view.contentEquals(other.view)
        override fun hashCode(): Int = ((matchId.hashCode() * 31 + seatIndex) * 31 + dealNumber) * 31 + position
        override fun toString(): String = "SeatView(matchId=$matchId, seat=$seatIndex, deal=$dealNumber, position=$position, ${view.size} bytes)"
    }

    /**
     * Phone to TV in party mode ([com.cardgames.core.multiplayer.TvParty]): who is playing on this
     * phone and, from the host's phone only, the room code of the table it has open.
     */
    data class PartyUpdate(
        val displayName: String,
        val tableRoomCode: String = "",
        val presetId: String = "",
        val leaving: Boolean = false
    ) : TableMessage()

    /** TV to one phone in party mode: who is here, who is host, and the table to join, if one is open. */
    data class PartyState(
        val playerNames: List<String>,
        val hostIndex: Int,
        val yourIndex: Int,
        val tableRoomCode: String = "",
        val presetId: String = "",
        /**
         * Beside [playerNames], and sent to the host only, whose tables keep a Seat for each phone by its
         * key. Blank for a player who is away.
         */
        val playerIds: List<String> = emptyList()
    ) : TableMessage() {
        val youAreHost: Boolean get() = yourIndex >= 0 && yourIndex == hostIndex
        val hostName: String? get() = playerNames.getOrNull(hostIndex)
    }

    /**
     * Names the room's Host. Sent by a Host handing the lobby on ([grantedByPeerId] and
     * [signatureHex] prove it, see [HostHandoffAuth]), or by a Host stating its own authority.
     * [matchId] is the room code while the room is in its lobby.
     */
    data class HostMigration(
        val matchId: String,
        val newHostPeerId: String,
        val term: Int,
        val grantedByPeerId: String = "",
        val signatureHex: String = "",
        /** Hosts who dropped and were replaced without handing over, oldest first. Each may reclaim the lobby. */
        val replacedHostPeerIds: List<String> = emptyList()
    ) : TableMessage()

    /**
     * Moves a Match in progress to another Hub, in three steps between the Hub and the Player it chose:
     * 1. The Hub sends the table ([state]) to see whether that device can rebuild it.
     * 2. The device answers with the [fingerprint] of what it rebuilt (blank if it couldn't).
     * 3. If that matches, the Hub sends the table as it is now with its signed [handoff], and is a Guest from then on.
     *
     * [state] holds the deal seed and every move, so it shows every Player's cards. It goes to that one device only.
     */
    data class TableHandover(
        val matchId: String,
        val handoverId: String,
        val state: ResyncState? = null,
        /** House rules agreed on that start with the next Deal, as a share code. Blank if there are none. */
        val pendingRulesetCode: String = "",
        val fingerprint: String = "",
        val handoff: HostMigration? = null
    ) : TableMessage()
}

/**
 * Signs and checks a Host's handoff of its room, so a peer that joins after the old Host has left
 * can still tell that the new one was really chosen. A handoff names the room code, in the lobby and mid-match.
 */
object HostHandoffAuth {
    /** Most replaced hosts a message may name; older ones are dropped. */
    const val MAX_REPLACED_HOSTS = 32

    private fun bytes(msg: TableMessage.HostMigration): ByteArray = (
        listOf(msg.matchId, msg.grantedByPeerId, msg.newHostPeerId).plus(msg.replacedHostPeerIds)
            .joinToString("|", prefix = "MCG-HOST-HANDOFF-V1|${msg.term}|") { "${it.length}:$it" }
        ).encodeToByteArray()

    /** A handoff from [profile] to [newHostPeerId]. Unsigned if the profile has no usable key. */
    fun grant(
        profile: PlayerProfile,
        roomCode: String,
        newHostPeerId: String,
        term: Int,
        replacedHostPeerIds: List<String> = emptyList()
    ): TableMessage.HostMigration {
        val unsigned = TableMessage.HostMigration(
            roomCode, newHostPeerId, term,
            grantedByPeerId = profile.publicKeyHex,
            replacedHostPeerIds = replacedHostPeerIds
        )
        val seed = runCatching { profile.privateKeyHex.hexToBytes() }.getOrNull()?.takeIf { it.size == 32 } ?: return unsigned
        return try {
            unsigned.copy(signatureHex = Ed25519.sign(bytes(unsigned), seed).toHex())
        } catch (_: Exception) {
            unsigned
        } finally {
            seed.fill(0)
        }
    }

    /** Whether [msg] was signed by the Host it says it came from, for the room [roomCode]. */
    fun verify(msg: TableMessage.HostMigration, roomCode: String): Boolean = runCatching {
        if (msg.matchId != roomCode || msg.signatureHex.isBlank()) return false
        val pub = msg.grantedByPeerId.hexToBytes()
        val sig = msg.signatureHex.hexToBytes()
        pub.size == 32 && sig.size == 64 && Ed25519.verify(bytes(msg), sig, pub)
    }.getOrDefault(false)
}

/**
 * End-to-end Ed25519 authentication for house-rule proposals and votes so a Hub relaying a
 * guest's proposal or vote on a Star/mixed table cannot forge another seated player's consent,
 * substitute a different proposal body under the same ID, replay consent from another session,
 * or roll back a voter's newer decision by replaying an older signed vote.
 */
object HouseRuleAuth {
    fun proposalDigestHex(
        matchId: String,
        proposerPeerId: String,
        proposalId: String,
        key: String,
        value: String
    ): String = sha256Hex(
        "MCG-HR-PROP-DIGEST-V1|${matchId.length}:$matchId|${proposerPeerId.length}:$proposerPeerId|" +
            "${proposalId.length}:$proposalId|${key.length}:$key|${value.length}:$value"
    )

    private fun proposalBytes(
        matchId: String,
        proposerPeerId: String,
        proposalId: String,
        key: String,
        value: String
    ): ByteArray = "MCG-HR-PROP-V2|${proposalDigestHex(matchId, proposerPeerId, proposalId, key, value)}"
        .encodeToByteArray()

    private fun voteBytes(
        proposalId: String,
        voterPeerId: String,
        approve: Boolean,
        proposalDigestHex: String,
        revision: Int
    ): ByteArray = (
        "MCG-HR-VOTE-V2|${proposalId.length}:$proposalId|${voterPeerId.length}:$voterPeerId|" +
            "$approve|${proposalDigestHex.length}:$proposalDigestHex|$revision"
        ).encodeToByteArray()

    private fun signOrEmpty(payload: ByteArray, privateKeyHex: String): String {
        val seed = runCatching { privateKeyHex.hexToBytes() }.getOrNull() ?: return ""
        if (seed.size != 32) return ""
        return try {
            Ed25519.sign(payload, seed).toHex()
        } catch (_: Exception) {
            ""
        } finally {
            seed.fill(0)
        }
    }

    fun signProposal(
        profile: PlayerProfile,
        proposalId: String,
        key: String,
        value: String,
        matchId: String = ""
    ): String = signOrEmpty(
        proposalBytes(matchId, profile.publicKeyHex, proposalId, key, value),
        profile.privateKeyHex
    )

    fun verifyProposal(msg: TableMessage.HouseRuleProposal, expectedMatchId: String = ""): Boolean = runCatching {
        if (msg.signatureHex.isBlank() || msg.proposedByPeerId.isBlank()) return false
        if (expectedMatchId.isNotBlank() && msg.matchId != expectedMatchId) return false
        val pub = msg.proposedByPeerId.hexToBytes()
        val sig = msg.signatureHex.hexToBytes()
        if (pub.size != 32 || sig.size != 64) return false
        Ed25519.verify(
            proposalBytes(msg.matchId, msg.proposedByPeerId, msg.proposalId, msg.key, msg.value),
            sig,
            pub
        )
    }.getOrDefault(false)

    fun signVote(
        profile: PlayerProfile,
        proposalId: String,
        approve: Boolean,
        proposalDigestHex: String,
        revision: Int
    ): String {
        if (proposalDigestHex.isBlank() || revision < 1) return ""
        return signOrEmpty(
            voteBytes(proposalId, profile.publicKeyHex, approve, proposalDigestHex, revision),
            profile.privateKeyHex
        )
    }

    fun verifyVote(msg: TableMessage.HouseRuleVote, expectedProposalDigestHex: String = ""): Boolean = runCatching {
        if (msg.signatureHex.isBlank() || msg.voterPeerId.isBlank() || msg.proposalDigestHex.isBlank() || msg.revision < 1) {
            return false
        }
        if (expectedProposalDigestHex.isNotBlank() && msg.proposalDigestHex != expectedProposalDigestHex) {
            return false
        }
        val pub = msg.voterPeerId.hexToBytes()
        val sig = msg.signatureHex.hexToBytes()
        if (pub.size != 32 || sig.size != 64) return false
        Ed25519.verify(
            voteBytes(msg.proposalId, msg.voterPeerId, msg.approve, msg.proposalDigestHex, msg.revision),
            sig,
            pub
        )
    }.getOrDefault(false)
}

/**
 * Deterministic in-memory transport supporting both Full-Mesh and Host-Star relay topologies (up to 32+ peers),
 * plus deterministic disconnect/reconnect fault injection for P2P resiliency tests.
 */
class InMemoryTransportHub(val starHostPeerId: String? = null) {
    private val listeners = linkedMapOf<String, (String, TableMessage) -> Unit>()
    private val disconnectListeners = linkedMapOf<String, (String) -> Unit>()
    private val reconnectListeners = linkedMapOf<String, () -> Unit>()
    private val disconnectedPeers = linkedSetOf<String>()
    var routedMessageCount: Int = 0
        private set

    fun simulateDisconnect(peerId: String) {
        if (!disconnectedPeers.add(peerId)) return
        for ((destId, cb) in disconnectListeners.entries.toList()) {
            if (destId == peerId || destId in disconnectedPeers) continue
            cb(peerId)
        }
    }

    fun simulateReconnect(peerId: String) {
        if (!disconnectedPeers.remove(peerId)) return
        reconnectListeners[peerId]?.invoke()
    }

    fun createTransport(peerId: String): PeerTransport = object : PeerTransport {
        override val localPeerId: String = peerId

        override fun sendToPeer(targetPeerId: String, message: TableMessage) {
            if (peerId in disconnectedPeers || targetPeerId in disconnectedPeers) return
            routedMessageCount++
            listeners[targetPeerId]?.invoke(peerId, message)
        }

        override fun broadcast(message: TableMessage) {
            if (peerId in disconnectedPeers) return
            for ((destId, listener) in listeners.entries.toList()) {
                if (destId == peerId || destId in disconnectedPeers) continue
                // In star topology, non-host broadcasts route to the host which relays downstream
                if (starHostPeerId != null && peerId != starHostPeerId && destId != starHostPeerId) continue
                routedMessageCount++
                listener(peerId, message)
            }
        }

        override fun setMessageListener(listener: (fromPeerId: String, message: TableMessage) -> Unit) {
            listeners[peerId] = listener
        }

        override fun connectedPeerIds(): Set<String> = listeners.keys - peerId - disconnectedPeers

        override fun setConnectionLifecycleListener(
            onPeerDisconnected: (peerId: String) -> Unit,
            onReconnected: () -> Unit
        ) {
            disconnectListeners[peerId] = onPeerDisconnected
            reconnectListeners[peerId] = onReconnected
        }
    }
}

/**
 * Two-Tier Match Session coordinator.
 * Enforces automatic Fair-Play Mode selection, Spectator Privacy, Rule Lock vs. Between-Deal voting,
 * Private Shuffling primitives, and Host-Dealt Star-Arbiter auditing.
 */
class CardTableSession(
    val profile: PlayerProfile,
    val transport: PeerTransport,
    val isSpectator: Boolean = false,
    private val rng: SecureRandom = SecureRandom(),
    /**
     * This device's own answer to "how many cards does this deal's deck have", from the game and the
     * rules the Host synced. A Guest audits against it rather than any size the Host claims. Null, or
     * a null answer, leaves the size unknown and no audit is recorded.
     */
    private val deckSizeFor: ((ruleset: Ruleset, seats: List<Seat>) -> Int?)? = null
) {
    val localPeerId: String = profile.publicKeyHex

    var matchId: String = ""
        private set
    var hostPeerId: String = ""
        private set
    var ruleset: Ruleset? = null
        private set
    var playTempo: PlayTempo = PlayTempo.TURN_BASED
        private set
    var fairPlayMode: FairPlayMode = FairPlayMode.PRIVATE_SHUFFLING
        private set
    var seats: List<Seat> = emptyList()
        private set
    var spectators: List<Spectator> = emptyList()
        private set

    // Active Deal cryptographic state
    private var activeDealId: String? = null
    private var activeParticipantOrder: List<String> = emptyList()
    private var privatePeer: PrivateShufflingPeer? = null
    private var lockedSlotCiphertexts: Map<Int, BigInteger> = emptyMap()
    private val receivedPrivateKeys: MutableMap<Int, MutableMap<String, BigInteger>> = HashMap()
    private val publicRevealedKeys: MutableMap<Int, MutableMap<String, BigInteger>> = HashMap()

    // Decrypted local Hand & Public Table cards
    val myPrivateHandSlotToCard: MutableMap<Int, Int> = linkedMapOf()
    val publicRevealedSlotToCard: MutableMap<Int, Int> = linkedMapOf()

    // Commit-Reveal tracking
    val verifiedCommits: MutableMap<String, MutableMap<String, SignedCommit>> = HashMap()
    val verifiedReveals: MutableMap<String, MutableMap<String, SignedReveal>> = HashMap()

    // Host-Dealt audit & race arbitration state
    var hostCommitment: HostDealCommitment? = null
        private set
    var lastAuditPassed: Boolean? = null
        private set

    /**
     * How many cards this table's deck has, as this device knows it from the game and its rules (the
     * Host sets it when it deals). A post-Deal audit only passes against this: a signed reveal proves
     * it matches the commitment, not that it holds the whole deck. Unknown, no audit is recorded.
     */
    var expectedDeckSize: Int? = null

    /** The last private-shuffle step this device accepted, so a repeat can't reset the deal. */
    private var acceptedShuffleStep: Pair<String, Int>? = null

    /** The deck that came with [acceptedShuffleStep], to tell a resend from a restarted shuffle. */
    private var acceptedShuffleDeck: List<String>? = null

    /** What this device sent on for [acceptedShuffleStep], so a resend gets it delivered again. */
    private var forwardedShuffleStep: Pair<String, TableMessage>? = null
    private var pendingHostAuditReveal: HostDealAuditReveal? = null
    /** Sticky per-deal flag set if any private grant or public reveal disagrees with an earlier observation for the same slot. */
    private var hasConflictingDealObservation: Boolean = false
    /** The deck order of the last passing audit for the active deal; later observations must match it. */
    private var auditedDeckOrder: List<Int>? = null
    private val hostRaceClaims: MutableMap<String, MutableList<RaceClaim>> = HashMap()
    val verifiedRaceVerdicts: MutableMap<String, RaceVerdict> = linkedMapOf()
    private var hostRaceSeq: Long = 0L
    private var hostTerm: Int = 0

    // Between-Deal House-Rule proposals
    private data class PendingProposal(
        val key: String,
        val value: String,
        val proposedByPeerId: String,
        val matchId: String,
        val digestHex: String,
        val votes: MutableMap<String, Boolean>,
        val voteRevisions: MutableMap<String, Int> = HashMap()
    )
    private val pendingProposals: MutableMap<String, PendingProposal> = HashMap()
    /** Votes that arrived before their proposal (no cross-sender ordering), applied once it is recorded. */
    private val earlyVotes: MutableMap<String, MutableMap<String, Pair<TableMessage.HouseRuleVote, Boolean>>> = LinkedHashMap()
    /** Monotonic per-proposal vote revision emitted by this device so older relayed votes cannot overwrite newer ones. */
    private val localVoteRevisions: MutableMap<String, Int> = HashMap()
    /**
     * Proposals this Match already decided, ID to digest (oldest first, bounded): a decided ballot is
     * final and can't be reopened. The digest tells a late vote for it from one for a reused ID.
     */
    private val decidedProposals = LinkedHashMap<String, String>()
    var lastRejectedReason: String? = null
        private set

    companion object {
        private const val MAX_DECK_CARDS = 1024
        private const val MAX_PENDING_PROPOSALS = 32
        private const val MAX_EARLY_VOTE_PROPOSALS = 64
        private const val MAX_EARLY_VOTES_PER_PROPOSAL = 64
        private const val MAX_EARLY_DIGESTS_PER_VOTER = 4
        private const val MAX_DECIDED_PROPOSAL_IDS = 256
    }

    init {
        transport.setMessageListener(::onMessage)
    }

    /** Allows a higher-level session coordinator to multiplex messages into this [CardTableSession]. */
    fun dispatchMessage(fromPeerId: String, message: TableMessage) = onMessage(fromPeerId, message)

    fun hostSetupLobby(
        matchId: String,
        ruleset: Ruleset,
        playTempo: PlayTempo,
        seats: List<Seat>,
        spectators: List<Spectator> = emptyList(),
        initialDealSeed: Long = 0L
    ) {
        val resolvedMode = FairPlayResolver.resolve(playTempo, seats.size)
        val sync = TableMessage.LobbySync(
            matchId = matchId,
            hostPeerId = localPeerId,
            rulesetCode = RulesetCodec.toShareCode(ruleset),
            playTempo = playTempo,
            fairPlayMode = resolvedMode,
            seats = seats,
            spectators = spectators,
            initialDealSeed = initialDealSeed
        )
        applyLobbySync(sync)
        transport.broadcast(sync)
    }

    /**
     * Starts a Deal using whichever Fair-Play Mode was resolved for this table:
     *  - PRIVATE_SHUFFLING: joint multi-peer Mental Poker shuffle + per-slot locking (Spectators excluded from keys).
     *  - HOST_DEALT: Host commits signed deck hash, distributes private hands only to active Seats (never Spectators).
     */
    /**
     * Peers that take part in the private-shuffle key chain. AI seats have no transport endpoint, so
     * only human seats shuffle and hold keys; slots dealt to an AI seat are released to the host, which runs the AI.
     */
    private fun shuffleParticipantPeers(seatList: List<Seat>): List<String> =
        if (fairPlayMode == FairPlayMode.PRIVATE_SHUFFLING) {
            orderedActiveSeatPeers(seatList.filter { !it.isAi })
        } else {
            orderedActiveSeatPeers(seatList)
        }

    private fun orderedActiveSeatPeers(seatList: List<Seat>): List<String> {
        val active = seatList.filter { !it.sittingOut }.map { it.peerId }
        return if (hostPeerId.isNotBlank() && hostPeerId in active) {
            listOf(hostPeerId) + active.filter { it != hostPeerId }
        } else {
            active
        }
    }

    @Synchronized
    private fun resetDealStateForNewDeal(dealId: String) {
        activeDealId = dealId
        myPrivateHandSlotToCard.clear()
        publicRevealedSlotToCard.clear()
        hasConflictingDealObservation = false
        auditedDeckOrder = null
        receivedPrivateKeys.clear()
        publicRevealedKeys.clear()
        lockedSlotCiphertexts = emptyMap()
        lastAuditPassed = null
        clearPhaseResults()
    }

    private fun hasSlotConflict(slot: Int, cardId: Int): Boolean {
        // After a passing audit, every later observation must match the deck order the Host revealed.
        val audited = auditedDeckOrder
        if (audited != null && (slot !in audited.indices || audited[slot] != cardId)) return true
        val priorPriv = myPrivateHandSlotToCard[slot]
        if (priorPriv != null && priorPriv != cardId) return true
        val priorPub = publicRevealedSlotToCard[slot]
        return priorPub != null && priorPub != cardId
    }

    @Synchronized
    private fun applyHostCommit(commitment: HostDealCommitment) {
        // Keep the first verified commitment and its recorded observations for this deal
        // so a duplicate or retransmitted HostCommitBroadcast cannot erase prior evidence.
        if (hostCommitment != null && activeDealId == commitment.dealId) {
            // If the commitment originally arrived before LobbySync, allow an identical retry
            // to populate expectedDeckSize from the now-synced rules without resetting observations.
            if (commitment == hostCommitment && expectedDeckSize == null && localPeerId != hostPeerId) {
                val rules = ruleset
                if (deckSizeFor != null && rules != null) expectedDeckSize = deckSizeFor.invoke(rules, seats)
            }
            return
        }
        if (activeDealId != commitment.dealId) clearPhaseResults()
        activeDealId = commitment.dealId
        hostCommitment = commitment
        if (localPeerId != hostPeerId) {
            val rules = ruleset
            if (deckSizeFor != null && rules != null) expectedDeckSize = deckSizeFor.invoke(rules, seats)
        }
        myPrivateHandSlotToCard.clear()
        publicRevealedSlotToCard.clear()
        hasConflictingDealObservation = false
        auditedDeckOrder = null
        lastAuditPassed = null
    }

    @Synchronized
    private fun recordHostPrivateGrant(dealId: String, targetPeerId: String, slotToCardId: Map<Int, Int>) {
        if (activeDealId != null && dealId != activeDealId) return
        if (isSpectator || targetPeerId != localPeerId) return
        for ((slot, cardId) in slotToCardId) {
            if (hasSlotConflict(slot, cardId)) {
                hasConflictingDealObservation = true
                lastAuditPassed = false
            }
            myPrivateHandSlotToCard[slot] = cardId
        }
    }

    @Synchronized
    private fun recordHostPublicReveal(dealId: String, slotId: Int, cardId: Int) {
        if (activeDealId != null && dealId != activeDealId) return
        if (hasSlotConflict(slotId, cardId)) {
            hasConflictingDealObservation = true
            lastAuditPassed = false
        }
        publicRevealedSlotToCard[slotId] = cardId
    }

    @Synchronized
    private fun verifyHostAudit(auditReveal: HostDealAuditReveal) {
        val commit = hostCommitment ?: return
        // A recorded conflict fails the deal whether or not the deck size is known yet.
        if (hasConflictingDealObservation) {
            lastAuditPassed = false
            return
        }
        val deckSize = expectedDeckSize
        if (deckSize == null) {
            lastAuditPassed = null
            return
        }
        val expectedCards = (0 until deckSize).toSet()
        // A host that ever showed a slot two different cards (privately or publicly) fails
        // the audit even if a later grant or reveal overwrites the slot with the committed card.
        val hasConflictingObservation = hasConflictingDealObservation ||
            myPrivateHandSlotToCard.any { (slot, privCard) ->
                val pubCard = publicRevealedSlotToCard[slot]
                pubCard != null && pubCard != privCard
            }
        val passed = !hasConflictingObservation && HostDealtAudit.verifyPostDealAudit(
            commit,
            auditReveal,
            publicRevealedSlotToCard + myPrivateHandSlotToCard,
            expectedCardIds = expectedCards
        )
        lastAuditPassed = passed
        if (passed) auditedDeckOrder = auditReveal.deckOrder
    }

    /** Commit/reveal results are per deal: drop the previous deal's so they cannot show under a reused phase ID. */
    private fun clearPhaseResults() {
        verifiedCommits.clear()
        verifiedReveals.clear()
        // Race verdicts and pending claims are also per deal.
        verifiedRaceVerdicts.clear()
        hostRaceClaims.clear()
    }

    private fun retryPendingSlotDecryptions() {
        val privSlots = receivedPrivateKeys.keys.toList()
        for (slotId in privSlots) {
            tryDecryptPrivateSlot(slotId)
        }
        val pubSlots = publicRevealedKeys.keys.toList()
        for (slotId in pubSlots) {
            tryDecryptPublicSlot(slotId)
        }
    }

    fun hostStartDeal(
        dealId: String,
        totalCards: Int,
        cardsPerSeat: Int,
        publicPoolCount: Int = 0
    ) {
        require(localPeerId == hostPeerId) { "Only the Host can initiate a Deal" }
        val activeSeatPeers = orderedActiveSeatPeers(seats)
        // Validate the whole allocation before touching state or publishing anything.
        require(cardsPerSeat >= 0 && publicPoolCount >= 0) { "Card counts must not be negative" }
        require(totalCards in 1..1024) { "A deck holds 1 to 1024 cards, not $totalCards" }
        val cardsNeeded = activeSeatPeers.size.toLong() * cardsPerSeat + publicPoolCount
        require(cardsNeeded <= totalCards) {
            "Deal needs $cardsNeeded cards (${activeSeatPeers.size} seats × $cardsPerSeat + $publicPoolCount public) but the deck has $totalCards"
        }
        activeParticipantOrder = shuffleParticipantPeers(seats)
        resetDealStateForNewDeal(dealId)
        expectedDeckSize = totalCards

        if (fairPlayMode == FairPlayMode.PRIVATE_SHUFFLING) {
            val peer = PrivateShufflingPeer(localPeerId, dealId, totalCards, rng)
            privatePeer = peer
            val shuffled = peer.shuffleAndEncryptDeck(peer.initialPlaintextDeck())
            val nextPeer = activeParticipantOrder.getOrNull(1)
            if (nextPeer != null) {
                transport.sendToPeer(nextPeer, TableMessage.ShufflePass(dealId, 1, shuffled.map { it.toString(16) }))
            } else {
                // The Host is the only human participant (AI Seats take no part in the chain): it runs
                // the lock stage itself and publishes the locked deck, as the last peer would.
                onMessage(localPeerId, TableMessage.LockSlotsPass(dealId, 0, shuffled.map { it.toString(16) }))
            }
        } else {
            val deckOrder = (0 until totalCards).shuffledWith(rng)
            val (commitment, auditReveal) = HostDealtAudit.createCommitment(profile, dealId, deckOrder, rng)
            hostCommitment = commitment
            pendingHostAuditReveal = auditReveal
            transport.broadcast(TableMessage.HostCommitBroadcast(commitment))

            var cursor = 0
            for (seatPeer in activeSeatPeers) {
                val handMap = linkedMapOf<Int, Int>()
                repeat(cardsPerSeat) {
                    val slot = cursor++
                    handMap[slot] = deckOrder[slot]
                }
                if (seatPeer == localPeerId) {
                    myPrivateHandSlotToCard.putAll(handMap)
                } else {
                    // Spectators are never in activeSeatPeers and never receive HostPrivateHandGrant
                    transport.sendToPeer(seatPeer, TableMessage.HostPrivateHandGrant(dealId, seatPeer, handMap))
                }
            }
            repeat(publicPoolCount) {
                val slot = cursor++
                val cardId = deckOrder[slot]
                publicRevealedSlotToCard[slot] = cardId
                transport.broadcast(TableMessage.HostPublicCardReveal(dealId, slot, cardId))
            }
        }
    }

    /**
     * Private Shuffling: deals a specific slot privately to [recipientPeerId].
     * Every active peer except [recipientPeerId] sends its inverse slot key directly to [recipientPeerId].
     * Spectators never receive private slot keys.
     */
    fun releaseSlotPrivatelyTo(slotId: Int, recipientPeerId: String) {
        if (isSpectator) return
        if (localPeerId == recipientPeerId) {
            // Our own draw: with no other human in the chain there are no keys to wait for, so open
            // the slot now. Otherwise this waits for the other peers' keys as before.
            tryDecryptPrivateSlot(slotId)
            return
        }
        val dealId = requireNotNull(activeDealId)
        val peer = requireNotNull(privatePeer)
        val keyHex = peer.releaseDecryptionKeyForSlot(slotId).toString(16)
        transport.sendToPeer(recipientPeerId, TableMessage.PrivateSlotKeyShare(dealId, slotId, keyHex))
    }

    /**
     * Private Shuffling: reveals a slot publicly (community card, table pool, played trick, Showdown).
     */
    fun revealSlotPublicly(slotId: Int) {
        if (isSpectator) return
        val dealId = requireNotNull(activeDealId)
        val peer = requireNotNull(privatePeer)
        val key = peer.releaseDecryptionKeyForSlot(slotId)
        val msg = TableMessage.PublicSlotKeyReveal(dealId, slotId, key.toString(16))
        recordPublicKey(localPeerId, slotId, key)
        transport.broadcast(msg)
    }

    // Private Shuffling pass (Hearts pass / President tax) is disabled: nothing calls it, and live
    // tables pass cards through Seat Views. Before enabling it, keep the sender's card until the
    // recipient confirms the slot, and make retries safe if that confirmation is lost (a send to a
    // disconnected peer is dropped today, which would lose the card).
    //
    // fun passSlotPrivately(slotId: Int, recipientPeerId: String) {
    //     if (isSpectator) return
    //     val dealId = requireNotNull(activeDealId)
    //     val peer = requireNotNull(privatePeer)
    //     val keyHex = peer.releaseDecryptionKeyForSlot(slotId).toString(16)
    //     transport.sendToPeer(recipientPeerId, TableMessage.PassCardKeyShare(dealId, slotId, recipientPeerId, keyHex))
    //     myPrivateHandSlotToCard.remove(slotId)
    // }

    /**
     * Marks a Poker/Vying slot as folded so its decryption key is never published.
     */
    fun foldPrivateSlot(slotId: Int) {
        privatePeer?.markSlotFoldedSecret(slotId)
    }

    fun submitCommitReveal(phaseId: String, choice: String): SignedReveal {
        val dealId = requireNotNull(activeDealId)
        val (commit, reveal) = CommitReveal.createCommit(profile, dealId, phaseId, choice, rng)
        recordCommit(commit)
        transport.broadcast(TableMessage.CommitBroadcast(commit))
        return reveal
    }

    fun broadcastReveal(reveal: SignedReveal) {
        recordReveal(reveal)
        transport.broadcast(TableMessage.RevealBroadcast(reveal))
    }

    fun hostPublishPostDealAudit() {
        require(localPeerId == hostPeerId) { "Only Host publishes post-Deal audit" }
        val reveal = requireNotNull(pendingHostAuditReveal)
        val expectedCards = (0 until requireNotNull(expectedDeckSize)).toSet()
        val ok = HostDealtAudit.verifyPostDealAudit(
            requireNotNull(hostCommitment),
            reveal,
            publicRevealedSlotToCard + myPrivateHandSlotToCard,
            expectedCardIds = expectedCards
        )
        lastAuditPassed = ok
        transport.broadcast(TableMessage.HostAuditBroadcast(reveal))
    }

    fun submitRealTimeRaceClaim(raceId: String, timestampMs: Long) {
        val dealId = requireNotNull(activeDealId)
        val claim = HostDealtAudit.signRaceClaim(profile, dealId, raceId, timestampMs)
        if (localPeerId == hostPeerId) {
            handleRaceClaimAtHost(claim)
        } else {
            transport.sendToPeer(hostPeerId, TableMessage.RaceClaimMessage(claim))
        }
    }

    fun hostFinalizeRace(raceId: String): RaceVerdict? {
        require(localPeerId == hostPeerId)
        val dealId = requireNotNull(activeDealId)
        val claims = hostRaceClaims.remove(raceId).orEmpty()
        val verdict = HostDealtAudit.arbitrateRace(profile, dealId, raceId, claims, ++hostRaceSeq) ?: return null
        verifiedRaceVerdicts[raceId] = verdict
        transport.broadcast(TableMessage.RaceVerdictBroadcast(verdict))
        return verdict
    }

    fun proposeBetweenDealHouseRule(proposalId: String, key: String, value: String): Boolean {
        val rs = requireNotNull(ruleset)
        if (rs.ruleLockEnabled) {
            lastRejectedReason = "Rule Lock is enabled for this Structured Match"
            return false
        }
        if (pendingProposals.containsKey(proposalId) || decidedProposals.containsKey(proposalId)) {
            // Peers ignore a repeated ID, so replacing it locally would let the two sides apply different values.
            lastRejectedReason = "A proposal with this ID is already pending"
            return false
        }
        if (pendingProposals.size >= MAX_PENDING_PROPOSALS) {
            // Peers drop proposals past this cap, so they could never vote on it.
            lastRejectedReason = "Too many house-rule proposals are pending"
            return false
        }
        if (pendingProposals.values.any { it.key == key }) {
            // Only one proposal per key may be pending, so concurrent values cannot complete in different orders.
            lastRejectedReason = "A proposal for this rule is already pending"
            return false
        }
        val effectiveMatchId = matchId
        val digestHex = HouseRuleAuth.proposalDigestHex(effectiveMatchId, localPeerId, proposalId, key, value)
        val prop = TableMessage.HouseRuleProposal(
            proposalId = proposalId,
            key = key,
            value = value,
            proposedByPeerId = localPeerId,
            signatureHex = HouseRuleAuth.signProposal(profile, proposalId, key, value, effectiveMatchId),
            matchId = effectiveMatchId
        )
        recordProposal(
            proposalId,
            PendingProposal(
                key = key,
                value = value,
                proposedByPeerId = localPeerId,
                matchId = effectiveMatchId,
                digestHex = digestHex,
                votes = mutableMapOf(localPeerId to true)
            )
        )
        transport.broadcast(prop)
        return true
    }

    fun voteOnHouseRule(proposalId: String, approve: Boolean) {
        if (isSpectator) return
        val prop = pendingProposals[proposalId]
        val digestHex = prop?.digestHex.orEmpty()
        val revision = (localVoteRevisions[proposalId] ?: 0) + 1
        localVoteRevisions[proposalId] = revision
        val vote = TableMessage.HouseRuleVote(
            proposalId = proposalId,
            voterPeerId = localPeerId,
            approve = approve,
            signatureHex = HouseRuleAuth.signVote(profile, proposalId, approve, digestHex, revision),
            proposalDigestHex = digestHex,
            revision = revision
        )
        applyHouseRuleVote(vote, isRelayedByHost = false)
        transport.broadcast(vote)
    }

    private fun isActiveParticipant(peerId: String): Boolean =
        activeParticipantOrder.isEmpty() || peerId in activeParticipantOrder

    private fun isValidMentalPokerDeck(deck: List<BigInteger>): Boolean =
        deck.size in 1..MAX_DECK_CARDS &&
            deck.all { CardCryptoGroup.isValidGroupElement(it) } &&
            deck.toSet().size == deck.size

    private fun onMessage(fromPeerId: String, msg: TableMessage) {
        val isFromCurrentHost = hostPeerId.isEmpty() || fromPeerId.isBlank() || fromPeerId == hostPeerId
        when (msg) {
            is TableMessage.LobbySync -> {
                if (!isFromCurrentHost) return
                applyLobbySync(msg)
            }

            is TableMessage.ShufflePass -> {
                if (isSpectator) return
                if (activeParticipantOrder.isNotEmpty()) {
                    val myIdx = activeParticipantOrder.indexOf(localPeerId)
                    if (myIdx <= 0 || msg.stepIndex != myIdx) return
                    if (fromPeerId.isNotBlank() && fromPeerId != activeParticipantOrder[myIdx - 1]) return
                }
                if (msg.deckHex.size !in 1..MAX_DECK_CARDS) return
                // The same step with the same deck is a resend: our forward probably never arrived (the
                // next peer was offline), so send it again rather than throw away the deal in progress.
                // A new deck under the same step is the previous peer restarting the shuffle: take it.
                if (acceptedShuffleStep == msg.dealId to msg.stepIndex && acceptedShuffleDeck == msg.deckHex) {
                    forwardedShuffleStep?.let { (to, out) -> transport.sendToPeer(to, out) }
                    return
                }
                val deck = runCatching { msg.deckHex.map { BigInteger(it, 16) } }.getOrNull() ?: return
                if (!isValidMentalPokerDeck(deck)) return
                acceptedShuffleStep = msg.dealId to msg.stepIndex
                acceptedShuffleDeck = msg.deckHex
                resetDealStateForNewDeal(msg.dealId)
                val peer = PrivateShufflingPeer(localPeerId, msg.dealId, deck.size, rng)
                privatePeer = peer
                val nextDeck = peer.shuffleAndEncryptDeck(deck)
                val nextIdx = msg.stepIndex + 1
                val forward: Pair<String, TableMessage>? = if (nextIdx < activeParticipantOrder.size) {
                    activeParticipantOrder[nextIdx] to
                        TableMessage.ShufflePass(msg.dealId, nextIdx, nextDeck.map { it.toString(16) })
                } else if (activeParticipantOrder.isNotEmpty()) {
                    // Begin LockSlotsPass from peer 0
                    activeParticipantOrder[0] to TableMessage.LockSlotsPass(msg.dealId, 0, nextDeck.map { it.toString(16) })
                } else null
                forwardedShuffleStep = forward
                forward?.let { (to, out) -> transport.sendToPeer(to, out) }
            }

            is TableMessage.LockSlotsPass -> {
                if (msg.lockedHex.size !in 1..MAX_DECK_CARDS) return
                val deck = runCatching { msg.lockedHex.map { BigInteger(it, 16) } }.getOrNull() ?: return
                if (!isValidMentalPokerDeck(deck)) return
                if (msg.stepIndex == activeParticipantOrder.size) {
                    // Only the final participant in the lock chain may publish the finalized locked deck
                    if (activeParticipantOrder.isNotEmpty() && fromPeerId.isNotBlank() &&
                        fromPeerId != activeParticipantOrder.last()
                    ) return
                    // Reject stale or mismatched final decks before replacing the active deal (M076)
                    if (!isSpectator) {
                        val expectedDeal = activeDealId
                        val peer = privatePeer
                        if (expectedDeal != null && msg.dealId != expectedDeal) return
                        if (peer != null && (peer.dealId != msg.dealId || deck.size != peer.totalCards)) return
                    } else if (activeDealId != null && msg.dealId != activeDealId) {
                        resetDealStateForNewDeal(msg.dealId)
                    } else {
                        activeDealId = msg.dealId
                    }
                    lockedSlotCiphertexts = deck.indices.associateWith { deck[it] }
                    retryPendingSlotDecryptions()
                    return
                }
                if (isSpectator) return
                if (activeParticipantOrder.isNotEmpty()) {
                    val myIdx = activeParticipantOrder.indexOf(localPeerId)
                    if (myIdx < 0 || msg.stepIndex != myIdx) return
                    val expectedPrev = if (myIdx == 0) activeParticipantOrder.last() else activeParticipantOrder[myIdx - 1]
                    if (fromPeerId.isNotBlank() && fromPeerId != expectedPrev) return
                }
                if (activeDealId != null && msg.dealId != activeDealId) return
                val peer = privatePeer ?: return
                if (deck.size != peer.totalCards) return
                val locked = runCatching { peer.applyPerSlotKeys(deck) }.getOrNull() ?: return
                val nextIdx = msg.stepIndex + 1
                if (nextIdx < activeParticipantOrder.size) {
                    transport.sendToPeer(
                        activeParticipantOrder[nextIdx],
                        TableMessage.LockSlotsPass(msg.dealId, nextIdx, locked.map { it.toString(16) })
                    )
                } else {
                    lockedSlotCiphertexts = locked.indices.associateWith { locked[it] }
                    retryPendingSlotDecryptions()
                    transport.broadcast(TableMessage.LockSlotsPass(msg.dealId, nextIdx, locked.map { it.toString(16) }))
                }
            }

            is TableMessage.PrivateSlotKeyShare -> {
                if (isSpectator) return
                if (activeDealId != null && msg.dealId != activeDealId) return
                if (fromPeerId.isBlank() || !isActiveParticipant(fromPeerId)) return
                val key = runCatching { BigInteger(msg.keyHex, 16) }.getOrNull() ?: return
                if (!CardCryptoGroup.isValidExponent(key)) return
                recordPrivateKey(fromPeerId, msg.slotId, key)
            }

            is TableMessage.PassCardKeyShare -> {
                if (isSpectator || msg.recipientPeerId != localPeerId) return
                if (activeDealId != null && msg.dealId != activeDealId) return
                if (fromPeerId.isBlank() || !isActiveParticipant(fromPeerId)) return
                val key = runCatching { BigInteger(msg.keyHex, 16) }.getOrNull() ?: return
                if (!CardCryptoGroup.isValidExponent(key)) return
                recordPrivateKey(fromPeerId, msg.slotId, key)
            }

            is TableMessage.PublicSlotKeyReveal -> {
                if (activeDealId != null && msg.dealId != activeDealId) return
                if (fromPeerId.isBlank() || !isActiveParticipant(fromPeerId)) return
                val key = runCatching { BigInteger(msg.keyHex, 16) }.getOrNull() ?: return
                if (!CardCryptoGroup.isValidExponent(key)) return
                recordPublicKey(fromPeerId, msg.slotId, key)
            }

            is TableMessage.ResignUndrawnKeys -> {
                if (isSpectator) return
                if (activeDealId != null && msg.dealId != activeDealId) return
                if (fromPeerId.isBlank() || !isActiveParticipant(fromPeerId)) return
                for ((slotId, hex) in msg.keysHex.entries.take(MAX_DECK_CARDS)) {
                    val key = runCatching { BigInteger(hex, 16) }.getOrNull() ?: continue
                    if (!CardCryptoGroup.isValidExponent(key)) continue
                    recordPrivateKey(fromPeerId, slotId, key)
                }
            }

            is TableMessage.CommitBroadcast -> {
                if (fromPeerId.isNotBlank() && msg.commit.peerId != fromPeerId) return
                if (activeDealId != null && msg.commit.dealId != activeDealId) return
                if (fromPeerId.isNotBlank() && !isActiveParticipant(fromPeerId)) return
                recordCommit(msg.commit)
            }
            is TableMessage.RevealBroadcast -> {
                if (fromPeerId.isNotBlank() && msg.reveal.peerId != fromPeerId) return
                if (activeDealId != null && msg.reveal.dealId != activeDealId) return
                if (fromPeerId.isNotBlank() && !isActiveParticipant(fromPeerId)) return
                recordReveal(msg.reveal)
            }

            is TableMessage.HostCommitBroadcast -> {
                if (!isFromCurrentHost) return
                if (hostPeerId.isNotEmpty() && msg.commitment.hostPublicKeyHex != hostPeerId) return
                if (HostDealtAudit.verifyCommitment(msg.commitment)) {
                    applyHostCommit(msg.commitment)
                }
            }

            is TableMessage.HostPrivateHandGrant -> {
                if (!isFromCurrentHost) return
                recordHostPrivateGrant(msg.dealId, msg.targetPeerId, msg.slotToCardId)
            }

            is TableMessage.HostPublicCardReveal -> {
                if (!isFromCurrentHost) return
                recordHostPublicReveal(msg.dealId, msg.slotId, msg.cardId)
            }

            is TableMessage.HostAuditBroadcast -> {
                if (!isFromCurrentHost) return
                verifyHostAudit(msg.auditReveal)
            }

            is TableMessage.RaceClaimMessage -> {
                if (fromPeerId.isNotBlank() && msg.claim.peerId != fromPeerId) return
                if (activeDealId != null && msg.claim.dealId != activeDealId) return
                if (fromPeerId.isNotBlank() && !isActiveParticipant(fromPeerId)) return
                if (localPeerId == hostPeerId) handleRaceClaimAtHost(msg.claim)
            }

            is TableMessage.RaceVerdictBroadcast -> {
                if (!isFromCurrentHost) return
                if (activeDealId != null && msg.verdict.dealId != activeDealId) return
                if (hostPeerId.isNotEmpty() && msg.verdict.hostPublicKeyHex != hostPeerId) return
                if (HostDealtAudit.verifyRaceVerdict(msg.verdict)) {
                    verifiedRaceVerdicts[msg.verdict.raceId] = msg.verdict
                }
            }

            is TableMessage.HouseRuleProposal -> {
                val senderMatches = fromPeerId.isBlank() || msg.proposedByPeerId == fromPeerId
                if (matchId.isNotEmpty() && msg.matchId.isNotEmpty() && msg.matchId != matchId) return
                val authenticatedHostRelay = !senderMatches && isFromCurrentHost &&
                    HouseRuleAuth.verifyProposal(msg, expectedMatchId = matchId)
                if (!senderMatches && !authenticatedHostRelay) return
                // Every ballot from another device must be signed; only a local one may be unsigned.
                val remote = fromPeerId.isNotBlank() && fromPeerId != localPeerId
                if (senderMatches && (remote || msg.signatureHex.isNotBlank()) &&
                    !HouseRuleAuth.verifyProposal(msg, expectedMatchId = matchId)
                ) return
                val rs = ruleset ?: return
                if (rs.ruleLockEnabled) {
                    lastRejectedReason = "Rejected proposal: Rule Lock is active"
                    return
                }
                val activeHumanPeers = seats.filter { !it.isAi && !it.sittingOut }.map { it.peerId }.toSet()
                if (activeHumanPeers.isNotEmpty() && msg.proposedByPeerId !in activeHumanPeers) return
                if (pendingProposals.containsKey(msg.proposalId) || decidedProposals.containsKey(msg.proposalId)) return
                // Concurrent proposals for one key: every peer keeps the one with the smaller proposal ID.
                val rival = pendingProposals.entries.firstOrNull { it.value.key == msg.key }
                if (rival != null) {
                    if (rival.key < msg.proposalId) return
                    pendingProposals.remove(rival.key)
                    lastRejectedReason = "Proposal ${rival.key} superseded by concurrent proposal ${msg.proposalId}"
                }
                if (pendingProposals.size >= MAX_PENDING_PROPOSALS) return
                val effectiveMatchId = msg.matchId.ifBlank { matchId }
                val digestHex = HouseRuleAuth.proposalDigestHex(
                    effectiveMatchId,
                    msg.proposedByPeerId,
                    msg.proposalId,
                    msg.key,
                    msg.value
                )
                recordProposal(
                    msg.proposalId,
                    PendingProposal(
                        key = msg.key,
                        value = msg.value,
                        proposedByPeerId = msg.proposedByPeerId,
                        matchId = effectiveMatchId,
                        digestHex = digestHex,
                        votes = mutableMapOf(msg.proposedByPeerId to true)
                    )
                )
            }

            is TableMessage.HouseRuleVote -> {
                val senderMatches = fromPeerId.isBlank() || msg.voterPeerId == fromPeerId
                val relayedByHost = !senderMatches && isFromCurrentHost
                if (!senderMatches && !relayedByHost) return
                // Every ballot from another device must be signed; only a local one may be unsigned.
                val remote = fromPeerId.isNotBlank() && fromPeerId != localPeerId
                if ((remote || msg.signatureHex.isNotBlank()) && !HouseRuleAuth.verifyVote(msg)) return
                applyHouseRuleVote(msg, isRelayedByHost = relayedByHost)
            }
            is TableMessage.HostMigration -> {
                if (msg.term <= hostTerm) return
                if (matchId.isNotEmpty() && msg.matchId != matchId) return
                val targetIsSeatedHuman = seats.isEmpty() ||
                    seats.any { !it.isAi && !it.sittingOut && it.peerId == msg.newHostPeerId }
                if (!targetIsSeatedHuman) return
                val hostIsAlive = hostPeerId.isNotEmpty() &&
                    (hostPeerId == localPeerId || hostPeerId in transport.connectedPeerIds())
                val isVoluntaryHandoff = hostPeerId.isNotEmpty() && fromPeerId == hostPeerId
                val isFailoverFromSelf = !hostIsAlive && (fromPeerId.isBlank() || fromPeerId == msg.newHostPeerId)
                if (isVoluntaryHandoff || isFailoverFromSelf) {
                    hostPeerId = msg.newHostPeerId
                    hostTerm = msg.term
                }
            }
            is TableMessage.PeerHello,
            is TableMessage.SeatMove,
            is TableMessage.PeerReady,
            is TableMessage.LobbyRulesPreview,
            is TableMessage.ResyncRequest,
            is TableMessage.ResyncState,
            is TableMessage.SeatView,
            is TableMessage.Callout,
            // A party room carries no table; see TvParty.
            is TableMessage.PartyUpdate,
            is TableMessage.PartyState,
            is TableMessage.TableHandover,
            is TableMessage.SeatBotTakeover -> Unit
        }
    }

    /** Follows the lobby Host the app settled on (it checks who may host before calling this). */
    fun followHost(newHostPeerId: String, term: Int) {
        hostPeerId = newHostPeerId
        hostTerm = term
    }

    private fun applyLobbySync(sync: TableMessage.LobbySync) {
        // Decode first: a sync with bad rules changes nothing, not just the lobby's identity.
        val syncedRuleset = RulesetCodec.fromShareCode(sync.rulesetCode)
        if (sync.matchId != matchId) {
            // Ballots belong to one Match: a new Match starts with none open, and may reuse an ID.
            pendingProposals.clear()
            localVoteRevisions.clear()
            decidedProposals.clear()
            // A held vote with a digest names its Match, so it stays: one for the old Match never
            // counts and one for the new Match may still be waiting for its proposal. A blank-digest
            // vote names no Match, so it goes.
            earlyVotes.values.forEach { bucket -> bucket.values.removeAll { (vote, _) -> vote.proposalDigestHex.isBlank() } }
            earlyVotes.values.removeAll { it.isEmpty() }
        }
        matchId = sync.matchId
        hostPeerId = sync.hostPeerId
        ruleset = syncedRuleset
        playTempo = sync.playTempo
        fairPlayMode = sync.fairPlayMode
        seats = sync.seats
        spectators = sync.spectators
        activeParticipantOrder = shuffleParticipantPeers(sync.seats)
    }

    private fun recordPrivateKey(fromPeerId: String, slotId: Int, key: BigInteger) {
        val map = receivedPrivateKeys.getOrPut(slotId) { HashMap() }
        map[fromPeerId] = key
        tryDecryptPrivateSlot(slotId)
    }

    private fun tryDecryptPrivateSlot(slotId: Int) {
        val expectedOtherKeys = activeParticipantOrder.size - 1
        val map = receivedPrivateKeys[slotId] ?: if (expectedOtherKeys <= 0) emptyMap() else return
        val cipher = lockedSlotCiphertexts[slotId]
        val peer = privatePeer
        if (cipher != null && peer != null && map.size >= expectedOtherKeys) {
            runCatching { peer.decryptOwnSlot(slotId, cipher, map.values) }
                .getOrNull()
                ?.let { myPrivateHandSlotToCard[slotId] = it }
        }
    }

    private fun recordPublicKey(fromPeerId: String, slotId: Int, key: BigInteger) {
        val map = publicRevealedKeys.getOrPut(slotId) { HashMap() }
        map[fromPeerId] = key
        tryDecryptPublicSlot(slotId)
    }

    private fun tryDecryptPublicSlot(slotId: Int) {
        val map = publicRevealedKeys[slotId] ?: return
        val cipher = lockedSlotCiphertexts[slotId]
        if (cipher != null && map.size >= activeParticipantOrder.size) {
            val verifier = privatePeer ?: PrivateShufflingPeer(localPeerId, activeDealId ?: "", lockedSlotCiphertexts.size, rng)
            val cardId = verifier.decryptPublicSlot(cipher, map.values)
            if (cardId != null) {
                publicRevealedSlotToCard[slotId] = cardId
            }
        }
    }

    private fun recordCommit(commit: SignedCommit) {
        if (!CommitReveal.verifyCommitSignature(commit)) return
        verifiedCommits.getOrPut(commit.phaseId) { HashMap() }[commit.peerId] = commit
    }

    private fun recordReveal(reveal: SignedReveal) {
        val commit = verifiedCommits[reveal.phaseId]?.get(reveal.peerId) ?: return
        if (!CommitReveal.verifyRevealAgainstCommit(commit, reveal)) return
        verifiedReveals.getOrPut(reveal.phaseId) { HashMap() }[reveal.peerId] = reveal
    }

    private fun handleRaceClaimAtHost(claim: RaceClaim) {
        if (HostDealtAudit.verifyRaceClaim(claim)) {
            hostRaceClaims.getOrPut(claim.raceId) { mutableListOf() } += claim
        }
    }

    private fun applyHouseRuleVote(vote: TableMessage.HouseRuleVote, isRelayedByHost: Boolean = false) {
        val rs = ruleset ?: return
        if (rs.ruleLockEnabled) return
        val activeHumanPeers = seats.filter { !it.isAi && !it.sittingOut }.map { it.peerId }.toSet()
        if (activeHumanPeers.isNotEmpty() && vote.voterPeerId !in activeHumanPeers) return
        val prop = pendingProposals[vote.proposalId]
        if (prop == null) {
            // A late vote for a decided ballot has nothing to wait for. A signed vote for another
            // digest may be for the next Match reusing the ID, so it is held.
            val decidedDigest = decidedProposals[vote.proposalId]
            if (decidedDigest != null &&
                (vote.proposalDigestHex.isBlank() || vote.proposalDigestHex == decidedDigest)
            ) return
            // Keep it until the proposal arrives; bound the buffer so unknown IDs cannot grow it without limit.
            // Revisions compete only within one proposal digest, so a vote for another digest can't
            // displace the voter's vote for the real proposal.
            val bufferKey = "${vote.voterPeerId}|${vote.proposalDigestHex}"
            val buffered = earlyVotes[vote.proposalId]
            val existing = buffered?.get(bufferKey)
            val supersedes = existing == null ||
                (existing.first.revision == 0 && vote.revision == 0) ||
                vote.revision > existing.first.revision
            if (!supersedes) return
            if (buffered != null) {
                // Each voter holds only a few digests per proposal, so one signer can't fill the
                // bucket and crowd out another Player's real early ballot.
                val fromVoter = buffered.keys.count { it.startsWith("${vote.voterPeerId}|") }
                if (bufferKey !in buffered && fromVoter >= MAX_EARLY_DIGESTS_PER_VOTER) return
                if (buffered.size < MAX_EARLY_VOTES_PER_PROPOSAL || bufferKey in buffered) {
                    buffered[bufferKey] = vote to isRelayedByHost
                }
            } else {
                // Full: make room, so proposals that never arrive can't block new ones.
                while (earlyVotes.size >= MAX_EARLY_VOTE_PROPOSALS) evictHeaviestVotersOldestEarlyVote()
                earlyVotes[vote.proposalId] = mutableMapOf(bufferKey to (vote to isRelayedByHost))
            }
            return
        }
        if (applyVerifiedVoteToProposal(prop, vote, isRelayedByHost)) {
            completeProposalIfDecided(vote.proposalId)
        }
    }

    /**
     * Drops the oldest held vote of whichever voter holds the most, so one signer filling the buffer
     * with IDs that never arrive displaces only their own votes before anyone else's.
     */
    private fun evictHeaviestVotersOldestEarlyVote() {
        val held = HashMap<String, Int>()
        earlyVotes.values.forEach { bucket -> bucket.values.forEach { (v, _) -> held[v.voterPeerId] = (held[v.voterPeerId] ?: 0) + 1 } }
        val heaviest = held.maxByOrNull { it.value }?.key ?: run { earlyVotes.clear(); return }
        val iterator = earlyVotes.entries.iterator()
        while (iterator.hasNext()) {
            val bucket = iterator.next().value
            val key = bucket.entries.firstOrNull { it.value.first.voterPeerId == heaviest }?.key ?: continue
            bucket.remove(key)
            if (bucket.isEmpty()) iterator.remove()
            return
        }
    }

    private fun applyVerifiedVoteToProposal(
        prop: PendingProposal,
        vote: TableMessage.HouseRuleVote,
        isRelayedByHost: Boolean
    ): Boolean {
        if (isRelayedByHost && !HouseRuleAuth.verifyVote(vote, prop.digestHex)) return false
        if (vote.proposalDigestHex.isNotBlank() && vote.proposalDigestHex != prop.digestHex) return false
        val prevRev = prop.voteRevisions[vote.voterPeerId] ?: 0
        if (prevRev > 0 && vote.revision <= prevRev) return false
        prop.votes[vote.voterPeerId] = vote.approve
        if (vote.revision > 0) prop.voteRevisions[vote.voterPeerId] = vote.revision
        return true
    }

    private fun recordProposal(proposalId: String, proposal: PendingProposal) {
        pendingProposals[proposalId] = proposal
        val early = earlyVotes.remove(proposalId) ?: return
        // Only votes for this proposal's digest count; oldest revision first so the newest stands.
        early.values
            .filter { (vote, _) -> vote.proposalDigestHex.isBlank() || vote.proposalDigestHex == proposal.digestHex }
            .filter { (vote, _) -> vote.voterPeerId !in proposal.votes }
            .sortedBy { (vote, _) -> vote.revision }
            .forEach { (vote, relayed) -> applyVerifiedVoteToProposal(proposal, vote, relayed) }
        completeProposalIfDecided(proposalId)
    }

    private fun completeProposalIfDecided(proposalId: String) {
        val rs = ruleset ?: return
        val prop = pendingProposals[proposalId] ?: return
        val activeHumanPeers = seats.filter { !it.isAi && !it.sittingOut }.map { it.peerId }.toSet()
        if (prop.votes.keys.containsAll(activeHumanPeers)) {
            if (activeHumanPeers.all { prop.votes[it] == true }) {
                ruleset = rs.withHouseRule(prop.key, prop.value)
            }
            pendingProposals.remove(proposalId)
            earlyVotes.remove(proposalId)
            decidedProposals[proposalId] = prop.digestHex
            while (decidedProposals.size > MAX_DECIDED_PROPOSAL_IDS) decidedProposals.remove(decidedProposals.keys.first())
        }
    }
}
