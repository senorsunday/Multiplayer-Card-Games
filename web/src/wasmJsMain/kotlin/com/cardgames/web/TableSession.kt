package com.cardgames.web

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cardgames.core.catalog.FamilyRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.deck.Card
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayTempo
import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.multiplayer.ConnectionEvent
import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.multiplayer.ConnectionSwitchCoordinator
import com.cardgames.core.multiplayer.HubRelay
import com.cardgames.core.protocol.MessageTurnCodec
import com.cardgames.core.protocol.TableMessage
import com.cardgames.web.net.LinkListener
import com.cardgames.web.net.PeerLink
import com.cardgames.web.net.RelayLink
import com.cardgames.web.net.RtcLink
import kotlin.random.Random

/**
 * One open table in this browser tab. A [HubSession] owns the authoritative Match and every
 * Seat Connection (docs/adr/0001); a [GuestSession] mirrors a Match hosted elsewhere over a Live
 * Connection; a [TurnGuestSession] plays one turn from a turn code and hands back a reply code.
 *
 * Moves travel as the controller's own serialized action history ("PLAY:seat:ids", "ACT:seat:id").
 * A move's sequence number is `dealNumber * 1_000_000 + index` in that Deal's history, so either side
 * can tell a duplicate (already applied) from a gap (ask for a resync) without extra bookkeeping.
 */
abstract class TableSession(val profile: PlayerProfile) {
    abstract var controller: TableMatchController
        protected set

    /** Bumped on every change so Compose re-reads the controller. */
    var tick by mutableStateOf(0)
        protected set
    var selectedCardIds by mutableStateOf(emptySet<Int>())
    var validationMessage by mutableStateOf<String?>(null)
    var banner by mutableStateOf<String?>(null)
        protected set

    var localeTag: String = "en"

    /** The Seat whose hand this screen shows right now. */
    abstract fun viewerSeat(): Int
    protected open val forceViewer: Boolean get() = false
    open val isNetworked: Boolean get() = false

    fun snapshot(): TableUiSnapshot {
        controller.localeTag = localeTag
        return controller.snapshot(defaultViewerSeat = viewerSeat(), localeTag = localeTag, forceViewerSeat = forceViewer)
    }

    protected fun changed() {
        tick++
    }

    /** Applies a move on this device; returns null when accepted or the reason it wasn't. */
    protected abstract fun submitLocal(seat: Int, apply: () -> String?): String?

    fun toggleCard(card: Card) {
        val snap = snapshot()
        if (!snap.canPlayCardsNow) {
            validationMessage = snap.cardPlayDisabledHint ?: GameplayLocalization.hint("cardsCannotPlay", localeTag)
            return
        }
        selectedCardIds = if (card.id in selectedCardIds) selectedCardIds - card.id else selectedCardIds + card.id
        validationMessage = null
    }

    fun playSelected() {
        val snap = snapshot()
        if (snap.isSpectatorView) return
        val chosen = snap.handCards.filter { it.id in selectedCardIds }
        playCards(snap.viewingSeatIndex, chosen)
    }

    fun playSeatCard(seat: Int, card: Card) = playCards(seat, listOf(card))

    private fun playCards(seat: Int, cards: List<Card>) {
        val reason = submitLocal(seat) {
            val result = controller.playSelectedCardsWithResult(seat, cards)
            if (result.accepted) null else (result.reason ?: GameplayLocalization.hint("moveNotLegal", localeTag))
        }
        if (reason == null) selectedCardIds = emptySet()
        validationMessage = reason
        changed()
    }

    fun triggerAction(seat: Int, actionId: String) {
        val effective = if (actionId == "NEXT_DEAL" && isNetworked) "NEXT_DEAL:${nonZeroSeed()}" else actionId
        pendingActionId = effective
        val reason = submitLocal(seat) { if (controller.triggerAction(seat, effective)) null else GameplayLocalization.hint("moveNotLegal", localeTag) }
        pendingActionId = null
        if (reason == null) selectedCardIds = emptySet()
        validationMessage = reason
        changed()
    }

    /** The action id being applied by [triggerAction], for sessions that forward it verbatim. */
    protected var pendingActionId: String? = null

    private var timerKey: String? = null
    private var timerStartMs = 0L

    /** Whether the Turn Timer runs for [seat] on its turn. Humans only; sessions narrow it further. */
    protected open fun timerApplies(seat: Int): Boolean =
        controller.seats.firstOrNull { it.seatIndex == seat }?.isAi == false && seat !in controller.botHeldSeats

    /**
     * Seconds left on the Turn Timer for the Seat on turn, or null when no timer is running. The clock
     * restarts whenever a move lands, so it measures the current turn on every device the same way.
     */
    fun turnCountdown(nowMs: Long): Int? {
        val timer = controller.ruleset.turnTimer
        if (!timer.enabled || timer.secondsPerTurn <= 0) return null
        val snap = controller.snapshot()
        if (snap.dealComplete || snap.awaitingPrivacyHandoffForSeat != null || !timerApplies(snap.activeSeatIndex)) {
            timerKey = null
            return null
        }
        val key = "${controller.dealNumber}:${controller.currentActionHistory().size}:${snap.activeSeatIndex}"
        if (key != timerKey) {
            timerKey = key
            timerStartMs = nowMs
        }
        return (timer.secondsPerTurn - ((nowMs - timerStartMs) / 1000).toInt()).coerceAtLeast(0)
    }

    fun confirmHandoff() {
        controller.confirmPassAndPlayHandoff()
        selectedCardIds = emptySet()
        validationMessage = null
        changed()
    }

    open fun close() {}

    protected fun nonZeroSeed(): Long {
        var s = 0L
        while (s == 0L) s = Random.nextLong()
        return s
    }

    companion object {
        const val DEAL_STRIDE = 1_000_000
        fun sequenceOf(deal: Int, index: Int) = deal * DEAL_STRIDE + index
    }
}

/** What a Seat's connection looks like from the Hub, for the Connections dialog and lobby. */
data class SeatLinkStatus(
    val seatIndex: Int,
    val name: String,
    val kind: ConnectionKind,
    val pending: ConnectionKind?,
    val state: String,
    val inviteText: String? = null
)

class HubSession(
    profile: PlayerProfile,
    private val registry: FamilyRegistry,
    preset: PresetMetadata,
    initial: TableMatchController,
    initialConnections: Map<Int, ConnectionKind>
) : TableSession(profile) {
    override var controller: TableMatchController = initial
    val preset: PresetMetadata = preset
    val tempo: PlayTempo = preset.playTempo
    val switcher = ConnectionSwitchCoordinator(initialConnections, tempo)
    private val relay = HubRelay()

    private var relayLink: RelayLink? = null
    var relayRoomCode by mutableStateOf<String?>(null)
        private set
    var relayError by mutableStateOf<String?>(null)
        private set
    private val rtcLinks = linkedMapOf<Int, RtcLink>()
    val rtcOffers = linkedMapOf<Int, String>()

    /** Seat -> identity key of the human who first took it (relay/WebRTC peer id, or turn-code signer). */
    private val seatOwner = linkedMapOf<Int, String>()
    private val seatNames = linkedMapOf<Int, String>()
    private val awaitingFirstJoin = initialConnections.filterValues { !it.isLocal && it.cadence != com.cardgames.core.multiplayer.ConnectionCadence.TURN_BY_TURN }.keys.toMutableSet()
    private var lastDeal = controller.dealNumber
    private var flushed = controller.currentActionHistory().size
    private var turnSequence = 1
    var handoffNotice by mutableStateOf<String?>(null)
    var showConnections by mutableStateOf(false)
    var learnerOverlay: com.cardgames.core.model.LearnerOverlayConfig = com.cardgames.core.model.LearnerOverlayConfig()

    override val isNetworked: Boolean
        get() = switcher.currentConnections().values.any { !it.isLocal }

    init {
        applyScreenSeats()
    }

    fun localSeats(): Set<Int> = switcher.currentConnections().filterValues { it.isLocal }.keys

    private fun applyScreenSeats() {
        controller.screenSharingSeats = localSeats()
    }

    override fun viewerSeat(): Int {
        val local = localSeats()
        val snapViewer = controller.snapshot().viewingSeatIndex
        return if (snapViewer in local) snapViewer else local.minOrNull() ?: 0
    }

    /** With no Local Seat the Hub screen is a table view only: show the table without any hand. */
    val isTableOnly: Boolean get() = localSeats().isEmpty()

    fun turnCodeSeatOnTurn(): Int? {
        val snap = controller.snapshot()
        if (snap.dealComplete) return null
        val kind = switcher.connectionOf(snap.activeSeatIndex) ?: return null
        return snap.activeSeatIndex.takeIf { kind.cadence == com.cardgames.core.multiplayer.ConnectionCadence.TURN_BY_TURN && it !in controller.botHeldSeats }
    }

    override fun submitLocal(seat: Int, apply: () -> String?): String? {
        if (seat !in localSeats() && seat !in controller.botHeldSeats) return "That Seat plays on another device."
        if (switcher.isPaused) return "The Match is paused until a human Player reconnects."
        val before = controller.dealNumber
        val reason = apply()
        if (reason == null) afterChange(dealChanged = controller.dealNumber != before)
        return reason
    }

    /** Runs one AI move when it's an AI's (or a bot-held Seat's) turn. Returns true if it moved. */
    fun stepAi(): Boolean {
        if (switcher.isPaused) return false
        val snap = controller.snapshot()
        if (snap.dealComplete || snap.awaitingPrivacyHandoffForSeat != null) return false
        val before = controller.dealNumber
        if (!controller.stepAiTurnIfNeeded()) return false
        afterChange(dealChanged = controller.dealNumber != before)
        return true
    }

    fun shouldStepAi(): Boolean {
        val snap = controller.snapshot()
        val seat = snap.seats.firstOrNull { it.seatIndex == snap.activeSeatIndex } ?: return false
        return !switcher.isPaused && !snap.dealComplete && snap.awaitingPrivacyHandoffForSeat == null &&
            (seat.isAi || seat.seatIndex in snap.botHeldSeats)
    }

    /**
     * The Turn Timer covers Seats playing live (Local, Same-room, Remote Live). A turn-code Seat
     * plays on its own schedule, and a Seat still joining or held after a drop has its own rules.
     */
    override fun timerApplies(seat: Int): Boolean {
        if (!super.timerApplies(seat) || switcher.isPaused) return false
        val kind = switcher.connectionOf(seat) ?: return false
        return kind.cadence != com.cardgames.core.multiplayer.ConnectionCadence.TURN_BY_TURN &&
            seat !in awaitingFirstJoin && !switcher.isHeld(seat)
    }

    /** When the Turn Timer runs out, the Hub plays a safe move for that Seat and sends it to everyone. */
    private fun enforceTurnTimer(now: Long) {
        if (turnCountdown(now) != 0) return
        val seat = controller.snapshot().activeSeatIndex
        val before = controller.dealNumber
        if (controller.autoPlayForTimeout(seat)) {
            selectedCardIds = emptySet()
            afterChange(dealChanged = controller.dealNumber != before)
        }
    }

    /** One-second housekeeping: hold expiry, queued switches reaching their Safe Point, banners, Turn Timer. */
    fun onTick() {
        val now = Browser.nowMs()
        handle(switcher.tick(now))
        applyReachedSafePoints(now)
        enforceTurnTimer(now)
        banner = when {
            switcher.isPaused -> "Paused: no human Player is connected. Play resumes when someone reconnects."
            else -> waitingBanner()
        }
        changed()
    }

    private fun waitingBanner(): String? {
        val snap = controller.snapshot()
        if (snap.dealComplete) return null
        val seat = snap.activeSeatIndex
        if (seat in controller.botHeldSeats) return null
        val name = snap.seats.firstOrNull { it.seatIndex == seat }?.displayName ?: "Seat ${seat + 1}"
        return when {
            seat in awaitingFirstJoin -> "Waiting for $name to join. Share their invite from Connections, or let an AI hold the Seat."
            switcher.isHeld(seat) -> "$name lost connection. Their Seat is held for a minute before an AI steps in."
            turnCodeSeatOnTurn() == seat -> "$name plays by turn code. Send them the turn, then import their reply."
            else -> null
        }
    }

    private fun applyReachedSafePoints(now: Long) {
        val snap = controller.snapshot()
        if (snap.dealComplete) {
            handle(switcher.onDealBoundary(now))
            return
        }
        for (seat in switcher.currentConnections().keys) {
            if (switcher.pendingSwitchFor(seat) == null) continue
            if (ConnectionSwitchCoordinator.isSafePoint(tempo, seat, snap.activeSeatIndex, snap.dealComplete)) {
                switcher.onSafePoint(seat, now)?.let { handle(listOf(it)) }
            }
        }
    }

    fun requestSwitch(seat: Int, to: ConnectionKind): String? {
        val snap = controller.snapshot()
        val ev = switcher.requestSwitch(
            seat, to,
            atSafePoint = ConnectionSwitchCoordinator.isSafePoint(tempo, seat, snap.activeSeatIndex, snap.dealComplete),
            nowMs = Browser.nowMs()
        )
        handle(listOf(ev))
        changed()
        return (ev as? ConnectionEvent.SwitchRefused)?.reason?.message
    }

    fun letAiHold(seat: Int, holding: Boolean) {
        controller.setSeatBotTakeover(seat, holding)
        if (holding) awaitingFirstJoin -= seat
        broadcastResync()
        changed()
    }

    private fun handle(events: List<ConnectionEvent>) {
        for (ev in events) when (ev) {
            is ConnectionEvent.SwitchApplied -> {
                // The Seat's old link no longer speaks for it.
                relay.linkFor(ev.seatIndex)?.let { relay.unbind(it) }
                rtcLinks.remove(ev.seatIndex)?.close()
                rtcOffers.remove(ev.seatIndex)
                seatOwner.remove(ev.seatIndex)
                // An AI that held the Seat on its old connection stops: the Seat waits for its Player.
                controller.setSeatBotTakeover(ev.seatIndex, false)
                if (ev.to.isLocal) {
                    awaitingFirstJoin -= ev.seatIndex
                    handoffNotice = "${seatName(ev.seatIndex)} now plays on this screen. Hand the device over before they look."
                } else if (ev.to.cadence != com.cardgames.core.multiplayer.ConnectionCadence.TURN_BY_TURN) {
                    awaitingFirstJoin += ev.seatIndex
                } else {
                    awaitingFirstJoin -= ev.seatIndex
                }
                applyScreenSeats()
                if (ev.needsPrivacyHandoff) controller.screenSharingSeats = localSeats()
            }
            is ConnectionEvent.HoldExpired -> {
                controller.setSeatBotTakeover(ev.seatIndex, true)
                broadcastResync()
            }
            is ConnectionEvent.SeatResumed -> controller.setSeatBotTakeover(ev.seatIndex, false)
            else -> Unit
        }
    }

    /** Shows a joining Player's own name at the table (rebuilt from the same seed and moves). */
    private fun renameSeat(seat: Int, raw: String) {
        val name = com.cardgames.core.model.BotIdentityCatalog.sanitizeHumanName(raw.take(24), "Player ${seat + 1}")
        seatNames[seat] = name
        if (seatName(seat) == name) return
        val base = controller.exportResyncState()
        val renamed = base.copy(seats = base.seats.map { if (it.seatIndex == seat) it.copy(displayName = name) else it })
        val rebuilt = runCatching { TableMatchController.fromResyncState(renamed, preset, controller.playMode) }.getOrNull() ?: return
        rebuilt.localeTag = controller.localeTag
        controller = rebuilt
        applyScreenSeats()
    }

    private fun seatName(seat: Int) = controller.seats.firstOrNull { it.seatIndex == seat }?.displayName ?: "Seat ${seat + 1}"

    // ---- Live links -------------------------------------------------------------------------

    private val listener = object : LinkListener {
        override fun onPeerConnected(link: PeerLink, peerId: String) {
            changed()
        }

        override fun onPeerDisconnected(link: PeerLink, peerId: String) {
            val linkKey = linkKey(link, peerId)
            val seat = relay.seatFor(linkKey) ?: return
            handle(switcher.onDisconnected(seat, Browser.nowMs()))
            changed()
        }

        override fun onMessage(link: PeerLink, peerId: String, message: TableMessage) {
            onLinkMessage(link, peerId, message)
        }

        override fun onStatus(link: PeerLink, status: String) {
            changed()
        }
    }

    private fun linkKey(link: PeerLink, peerId: String) = if (link is RelayLink) "relay:$peerId" else link.linkId

    /** Opens the shared relay room the first time any Seat uses a room code. */
    fun ensureRelayRoom() {
        if (relayLink?.isOpen == true || relayLink != null && relayRoomCode == null && relayError == null) return
        relayError = null
        val link = RelayLink(WebPrefs.relayUrl, profile, listener)
        relayLink = link
        link.host(maxPeers = relayRoomCapacity(), onRoom = { relayRoomCode = it; changed() }, onError = { relayError = it; relayRoomCode = null; relayLink = null; changed() })
    }

    /**
     * Room size: the Hub plus every human Seat, since any of them may switch to the room code
     * mid-match. Sizing for all of them up front means a switch never finds the room full.
     */
    private fun relayRoomCapacity(): Int = (switcher.currentConnections().size + 1).coerceIn(2, 32)

    fun relaySafetyCode(seat: Int): String? {
        val owner = seatOwner[seat] ?: return null
        return relayLink?.safetyCodeFor(owner)
    }

    fun createRtcInvite(seat: Int) {
        rtcLinks.remove(seat)?.close()
        rtcOffers.remove(seat)
        val link = RtcLink.createOffer(listener) { l, offer ->
            if (offer != null) rtcOffers[seat] = offer
            else relayError = "This browser couldn't create a WebRTC invite"
            changed()
        }
        rtcLinks[seat] = link
        relay.bind(link.linkId, seat)
    }

    fun completeRtcInvite(seat: Int, answer: String, onResult: (Boolean) -> Unit) {
        val link = rtcLinks[seat] ?: return onResult(false)
        link.completeWithAnswer(answer, onResult)
    }

    private fun onLinkMessage(link: PeerLink, peerId: String, message: TableMessage) {
        val key = linkKey(link, peerId)
        when (message) {
            is TableMessage.PeerHello -> {
                val seat = relay.seatFor(key) ?: claimSeatFor(link, peerId, message.peerId) ?: run {
                    link.send(peerId, TableMessage.SeatBotTakeover(controller.matchId, -1, false))
                    return
                }
                if (link is RtcLink) link.remotePeerId = message.peerId
                seatOwner.getOrPut(seat) { message.peerId }
                renameSeat(seat, message.displayName)
                awaitingFirstJoin -= seat
                handle(switcher.onConnected(seat, Browser.nowMs()))
                sendResync(link, peerId, seat)
                changed()
            }
            is TableMessage.SeatMove -> acceptRemoteMove(key, link, peerId, message)
            is TableMessage.ResyncRequest -> relay.seatFor(key)?.let { sendResync(link, peerId, it) }
            else -> Unit
        }
    }

    /** A relay guest takes the Seat that already belongs to their key, else the next free room-code Seat. */
    private fun claimSeatFor(link: PeerLink, transportPeer: String, helloPeerId: String): Int? {
        if (link !is RelayLink || transportPeer != helloPeerId) return null
        val relaySeats = switcher.currentConnections().filterValues { it == ConnectionKind.RELAY_ROOM_CODE }.keys.sorted()
        val seat = relaySeats.firstOrNull { seatOwner[it] == helloPeerId }
            ?: relaySeats.firstOrNull { it !in seatOwner && relay.linkFor(it) == null }
            ?: return null
        relay.bind(linkKey(link, transportPeer), seat)
        return seat
    }

    private fun acceptRemoteMove(key: String, link: PeerLink, peerId: String, move: TableMessage.SeatMove) {
        if (move.matchId != controller.matchId || switcher.isPaused) return
        val outcome = relay.acceptFromLink(key, move.seatIndex, move.encodedAction)
        if (outcome is HubRelay.Outcome.Rejected) return
        val entrySeat = move.encodedAction.split(":").getOrNull(1)?.toIntOrNull()
        if (entrySeat != move.seatIndex) return
        val isNextDeal = move.encodedAction.startsWith("ACT:${move.seatIndex}:NEXT_DEAL")
        // A guest may start the next Deal only once this one is over, and only from the position it
        // saw end, so a stale request can't skip a later Deal.
        if (isNextDeal && !controller.isDealComplete()) return
        val expected = TableSession.sequenceOf(controller.dealNumber, controller.currentActionHistory().size)
        if (move.sequenceNumber != expected) {
            relay.seatFor(key)?.let { sendResync(link, peerId, it) }
            return
        }
        val before = controller.dealNumber
        val ok = controller.applySerializedAction(move.encodedAction)
        if (!ok) {
            relay.seatFor(key)?.let { sendResync(link, peerId, it) }
            return
        }
        afterChange(dealChanged = controller.dealNumber != before)
        changed()
    }

    private fun afterChange(dealChanged: Boolean) {
        if (dealChanged || controller.dealNumber != lastDeal) {
            lastDeal = controller.dealNumber
            flushed = controller.currentActionHistory().size
            handle(switcher.onDealBoundary(Browser.nowMs()))
            broadcastResync()
            return
        }
        val history = controller.currentActionHistory()
        if (history.size < flushed) {
            flushed = history.size
            broadcastResync()
            return
        }
        for (i in flushed until history.size) {
            val entry = history[i]
            val seat = entry.split(":").getOrNull(1)?.toIntOrNull() ?: continue
            val msg = TableMessage.SeatMove(controller.matchId, TableSession.sequenceOf(controller.dealNumber, i), seat, entry)
            forEachLinkedPeer { link, peer, _ -> link.send(peer, msg) }
        }
        flushed = history.size
        applyReachedSafePoints(Browser.nowMs())
    }

    private fun forEachLinkedPeer(block: (PeerLink, String, Int) -> Unit) {
        for ((key, seat) in relay.linkedSeats()) {
            if (key.startsWith("relay:")) {
                val link = relayLink ?: continue
                val peer = key.removePrefix("relay:")
                if (peer in link.connectedPeers()) block(link, peer, seat)
            } else {
                val link = rtcLinks[seat] ?: continue
                link.connectedPeers().firstOrNull()?.let { block(link, it, seat) }
            }
        }
    }

    private fun broadcastResync() = forEachLinkedPeer { link, peer, seat -> sendResync(link, peer, seat) }

    /** A Guest learns which Seat is theirs because only that Seat carries their key. */
    private fun resyncFor(seat: Int, ownerKey: String): TableMessage.ResyncState {
        val base = controller.exportResyncState()
        return base.copy(seats = base.seats.map { s ->
            when {
                s.seatIndex == seat -> s.copy(peerId = ownerKey, displayName = seatNames[seat] ?: s.displayName)
                s.peerId == ownerKey -> s.copy(peerId = "seat-${s.seatIndex}")
                else -> s
            }
        })
    }

    private fun sendResync(link: PeerLink, peer: String, seat: Int) {
        val owner = seatOwner[seat] ?: (if (link is RtcLink) link.remotePeerId else peer)
        link.send(peer, resyncFor(seat, owner))
    }

    // ---- Turn codes (Messenger, QR scan, NFC tap) -------------------------------------------

    /** A signed turn code for the turn-code Seat that's on turn, or null if none is. */
    fun buildTurnCode(): String? {
        val seat = turnCodeSeatOnTurn() ?: return null
        val owner = seatOwner[seat] ?: "turn-seat-$seat"
        val packet = MessageTurnCodec.createSignedPacket(
            resyncState = resyncFor(seat, owner),
            profile = profile,
            turnSequence = turnSequence,
            lastActionSummary = "Your turn: ${seatName(seat)}"
        )
        return MessageTurnCodec.encode(packet)
    }

    fun turnLink(code: String): String = "${Browser.siteBase()}#turn=$code"

    /**
     * Imports a reply turn code. The reply must continue this exact Deal, contain only moves for the
     * Seat on turn, and (after the first reply) be signed by the same key as that Seat's earlier replies.
     */
    fun importTurnCode(raw: String): String? {
        val code = MessageTurnCodec.extractCode(raw) ?: return "That doesn't look like a turn code."
        val packet = runCatching { MessageTurnCodec.decode(code) }.getOrNull() ?: return "That turn code is damaged."
        if (!packet.verifySignature()) return "That turn code's signature doesn't check out."
        val r = packet.resyncState
        if (r.matchId != controller.matchId) return "That turn code is for a different Match."
        if (r.dealNumber != controller.dealNumber) return "That turn code is for a different Deal."
        val seat = turnCodeSeatOnTurn() ?: return "No turn-code Player is on turn right now."
        val known = seatOwner[seat]
        if (known != null && known != packet.senderPeerId) return "That reply was signed by someone other than ${seatName(seat)}."
        val history = controller.currentActionHistory()
        if (r.actionHistory.size <= history.size || r.actionHistory.subList(0, history.size) != history) {
            return "That reply doesn't continue this table's moves. Send the latest turn again."
        }
        val fresh = r.actionHistory.drop(history.size)
        if (fresh.any { it.split(":").getOrNull(1)?.toIntOrNull() != seat }) return "That reply contains moves for other Seats."
        // Check the whole reply on a copy first, so a bad move part-way through changes nothing here.
        val trial = runCatching { TableMatchController.fromResyncState(controller.exportResyncState(), preset, controller.playMode) }.getOrNull()
            ?: return "Couldn't check that reply. Send the latest turn again."
        if (!fresh.all { trial.applySerializedAction(it) }) return "A move in that reply isn't legal here."
        for (entry in fresh) {
            if (!controller.applySerializedAction(entry)) return "A move in that reply isn't legal here."
        }
        seatOwner.getOrPut(seat) { packet.senderPeerId }
        renameSeat(seat, packet.senderName)
        turnSequence++
        afterChange(dealChanged = false)
        changed()
        return null
    }

    fun statuses(): List<SeatLinkStatus> = switcher.currentConnections().entries.sortedBy { it.key }.map { (seat, kind) ->
        val state = when {
            kind.isLocal -> "On this screen"
            seat in controller.botHeldSeats -> "AI is holding this Seat"
            seat in awaitingFirstJoin -> "Not joined yet"
            switcher.isHeld(seat) -> "Reconnecting…"
            kind.cadence == com.cardgames.core.multiplayer.ConnectionCadence.TURN_BY_TURN -> if (seatOwner[seat] != null) "Plays by turn code" else "Waiting for first turn code"
            else -> "Connected"
        }
        SeatLinkStatus(seat, seatNames[seat] ?: seatName(seat), kind, switcher.pendingSwitchFor(seat), state)
    }

    override fun close() {
        relayLink?.close()
        rtcLinks.values.forEach { it.close() }
    }

    companion object {
        fun playModeFor(connections: Map<Int, ConnectionKind>): PlayMode {
            val local = connections.values.filter { it.isLocal }
            return when {
                local.isNotEmpty() && local.all { it == ConnectionKind.SPLIT_TABLE } -> PlayMode.SPLIT_TABLE
                local.size >= 2 -> PlayMode.PASS_AND_PLAY
                connections.values.any { !it.isLocal } -> PlayMode.PASS_AND_PLAY
                else -> PlayMode.SOLO_AI
            }
        }
    }
}

/** A Seat played from this browser over a Live Connection to someone else's Hub. */
class GuestSession(
    profile: PlayerProfile,
    private val registry: FamilyRegistry,
    private val link: PeerLink,
    private val hubPeerId: String,
    first: TableMessage.ResyncState,
    preset: PresetMetadata
) : TableSession(profile) {
    override var controller: TableMatchController = TableMatchController.fromResyncState(first, preset, PlayMode.WEBRTC_P2P)
    private var mySeat = seatFrom(first)
    var connected by mutableStateOf(true)
        private set

    override val isNetworked: Boolean get() = true
    override val forceViewer: Boolean get() = true
    override fun viewerSeat(): Int = mySeat

    private fun seatFrom(r: TableMessage.ResyncState) = r.seats.firstOrNull { it.peerId == profile.publicKeyHex }?.seatIndex ?: 0

    override fun submitLocal(seat: Int, apply: () -> String?): String? {
        if (seat != mySeat) return "You can only move for your own Seat."
        if (!connected) return "Reconnecting to the host…"
        val deal = controller.dealNumber
        val before = controller.currentActionHistory().size
        val reason = apply()
        if (reason != null) return reason
        if (controller.dealNumber != deal) {
            // NEXT_DEAL isn't part of the new Deal's history. It carries the finished Deal's position,
            // so the Hub only starts the Deal after the one this Player saw end.
            val action = pendingActionId ?: return null
            link.send(hubPeerId, TableMessage.SeatMove(controller.matchId, sequenceOf(deal, before), mySeat, "ACT:$mySeat:$action"))
            return null
        }
        val history = controller.currentActionHistory()
        for (i in before until history.size) {
            link.send(hubPeerId, TableMessage.SeatMove(controller.matchId, sequenceOf(deal, i), mySeat, history[i]))
        }
        return null
    }

    fun onMessage(message: TableMessage) {
        when (message) {
            is TableMessage.ResyncState -> {
                val preset = registry.getPreset(message.presetId) ?: return
                controller = TableMatchController.fromResyncState(message, preset, PlayMode.WEBRTC_P2P)
                mySeat = seatFrom(message)
                selectedCardIds = emptySet()
                changed()
            }
            is TableMessage.SeatMove -> {
                if (message.matchId != controller.matchId) return
                val deal = message.sequenceNumber / DEAL_STRIDE
                val index = message.sequenceNumber % DEAL_STRIDE
                val history = controller.currentActionHistory()
                when {
                    deal != controller.dealNumber -> requestResync()
                    index < history.size -> if (history[index] != message.encodedAction) requestResync()
                    index == history.size -> if (!controller.applySerializedAction(message.encodedAction)) requestResync()
                    else -> requestResync()
                }
                changed()
            }
            is TableMessage.SeatBotTakeover -> if (message.seatIndex == -1) {
                banner = "The host has no free Seat for you."
                changed()
            }
            else -> Unit
        }
    }

    private fun requestResync() = link.send(hubPeerId, TableMessage.ResyncRequest(controller.matchId, profile.publicKeyHex, profile.displayName))

    fun onDisconnected() {
        connected = false
        banner = "Lost the connection to the host. Your Seat is held for a minute; rejoin with the same invite."
        changed()
    }

    override fun close() = link.close()
}

/** One turn played from a turn code; the reply code goes back to the Hub. */
class TurnGuestSession(
    profile: PlayerProfile,
    val packet: MessageTurnCodec.TurnPacket,
    preset: PresetMetadata
) : TableSession(profile) {
    override var controller: TableMatchController = TableMatchController.fromResyncState(packet.resyncState, preset, PlayMode.SMS_MMS_RCS)
    val mySeat: Int = controller.snapshot().activeSeatIndex
    private val startSize = controller.currentActionHistory().size

    override val forceViewer: Boolean get() = true
    override fun viewerSeat(): Int = mySeat

    /** A turn from a turn code is played whenever it's opened: no clock. */
    override fun timerApplies(seat: Int): Boolean = false

    val turnFinished: Boolean
        get() {
            val snap = controller.snapshot()
            return controller.currentActionHistory().size > startSize && (snap.dealComplete || snap.activeSeatIndex != mySeat)
        }

    override fun submitLocal(seat: Int, apply: () -> String?): String? {
        if (seat != mySeat) return "You can only move for your own Seat."
        if (turnFinished) return "Your turn is done. Send the reply code back."
        val before = controller.dealNumber
        val reason = apply()
        if (reason == null && controller.dealNumber != before) return "The host starts the next Deal."
        return reason
    }

    fun replyCode(): String {
        val reply = MessageTurnCodec.createSignedPacket(
            resyncState = controller.exportResyncState(),
            profile = profile,
            turnSequence = packet.turnSequence + 1,
            lastActionSummary = "${profile.displayName} played"
        )
        return MessageTurnCodec.encode(reply)
    }
}
