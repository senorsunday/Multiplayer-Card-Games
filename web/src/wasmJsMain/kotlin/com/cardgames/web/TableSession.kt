package com.cardgames.web

import com.cardgames.core.multiplayer.SeatViews
import com.cardgames.core.multiplayer.RemoteMoveGate
import com.cardgames.core.storage.LocalMatchOutcome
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
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.ConnectionEvent
import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.multiplayer.ConnectionSwitchCoordinator
import com.cardgames.core.multiplayer.HubRelay
import com.cardgames.core.multiplayer.TurnWatch
import com.cardgames.core.protocol.MessageTurnCodec
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.storage.HostedSeat
import com.cardgames.core.storage.HostedTable
import com.cardgames.core.table.QuickCallout
import com.cardgames.core.table.ShownCallout
import com.cardgames.core.table.TableCallouts
import com.cardgames.core.table.toggleSelection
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

    /** True at a table where people on other devices take turns with this one's, so a turn can come unseen. */
    open val hasTurnsToWaitFor: Boolean get() = false

    /** True while the table waits for a Player on this screen. */
    open val waitsForPlayer: Boolean get() = false

    protected open fun changed() {
        tick++
        recordFinishedDeal()
        TurnAlerts.onTableChanged(this)
    }

    /** Where this Player's statistics and replays go; null records nothing. */
    var records: PlayRecords? = null
        set(value) {
            field = value
            // A Deal that was over before this table opened here was counted then, or wasn't played here.
            dealRecorded = controller.isDealComplete()
        }
    /** True while the finished Deal on the table is already in [records]. */
    private var dealRecorded = false

    /** Who plays [seat], for the head-to-head record. */
    protected open fun opponentKey(seat: Seat): String = seat.peerId

    /**
     * Records each Deal as it ends and not only on leaving, because a tab can be closed at any time. The
     * Match still counts once: its latest result replaces the one before.
     */
    private fun recordFinishedDeal() {
        val store = records ?: return
        if (!controller.isDealComplete()) {
            dealRecorded = false
            return
        }
        if (dealRecorded) return
        dealRecorded = true
        recordOutcome(store)
        // A Guest doesn't know the whole Deal, only its own view of it.
        if (!controller.isSeatViewMirror) runCatching { store.recordDeal(controller.exportReplayRecord(Browser.nowMs())) }
    }

    /** The table closes: a Match left between Deals or during one counts as it stands. */
    fun recordLeaving() {
        val store = records ?: return
        if (!dealRecorded) recordOutcome(store)
        records = null
    }

    private fun recordOutcome(store: PlayRecords) {
        LocalMatchOutcome.of(controller, profile.publicKeyHex) { opponentKey(it) }?.let { store.recordMatch(it) }
    }

    /** Applies a move on this device; returns null when accepted or the reason it wasn't. */
    protected abstract fun submitLocal(seat: Int, apply: () -> String?): String?

    fun toggleCard(card: Card) {
        val snap = snapshot()
        if (!snap.canPlayCardsNow) {
            validationMessage = snap.cardPlayDisabledHint ?: GameplayLocalization.hint("cardsCannotPlay", localeTag)
            return
        }
        selectedCardIds = snap.toggleSelection(selectedCardIds, card)
        validationMessage = null
    }

    fun playSelected() {
        val snap = snapshot()
        if (snap.isSpectatorView) return
        val chosen = snap.handCards.filter { it.id in selectedCardIds }
        playCards(snap.viewingSeatIndex, chosen)
    }

    fun playSeatCards(seat: Int, cards: List<Card>) = playCards(seat, cards)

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
        // A Guest asks for the next Deal; only the Hub shuffles it.
        val effective = if (actionId == "NEXT_DEAL" && isNetworked && !controller.isSeatViewMirror) "NEXT_DEAL:${nonZeroSeed()}" else actionId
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
        val key = "${controller.dealNumber}:${controller.currentActionCount()}:${snap.activeSeatIndex}"
        if (key != timerKey) {
            timerKey = key
            timerStartMs = nowMs
        }
        return (timer.secondsPerTurn - ((nowMs - timerStartMs) / 1000).toInt()).coerceAtLeast(0)
    }

    private var said by mutableStateOf(TableCallouts())
    /** What Players have just called out at this table. */
    val callouts: List<ShownCallout> get() = said.at(controller.matchId)

    /** False where nobody else would hear a callout, or no Player is on this screen to make one. */
    open val canCallOut: Boolean get() = true

    /** Calls out to everyone at the table, as the Player whose hand this screen shows. */
    open fun callOut(callout: QuickCallout) {
        val mine = TableMessage.Callout(controller.matchId, viewerSeat(), callout)
        if (showCallout(mine, TableCallouts.OWN_GAP_MS)) passOn(mine)
    }

    /** Sends a callout made or accepted here to the other devices at the table. */
    protected open fun passOn(callout: TableMessage.Callout) {}

    /** Shows [callout] on this screen. False if it isn't from this table, or follows that Seat's last one too soon. */
    protected fun showCallout(callout: TableMessage.Callout, gapMs: Long): Boolean {
        if (callout.matchId != controller.matchId || controller.seats.none { it.seatIndex == callout.seatIndex }) return false
        said = said.plus(callout.matchId, callout.seatIndex, callout.callout, Browser.nowMs(), gapMs) ?: return false
        return true
    }

    fun confirmHandoff() {
        controller.confirmPassAndPlayHandoff()
        selectedCardIds = emptySet()
        validationMessage = null
        changed()
    }

    /** False when nothing is lost by leaving, so the player isn't asked. */
    open val asksBeforeLeaving: Boolean get() = true

    /** What leaving the table does, for the question asked first. */
    abstract fun leavingMeans(): String

    open fun close() {}

    protected fun nonZeroSeed(): Long {
        var s = 0L
        while (s == 0L) s = Random.nextLong()
        return s
    }

    companion object {
        const val DEAL_STRIDE = RemoteMoveGate.DEAL_STRIDE
        fun sequenceOf(deal: Int, index: Int) = RemoteMoveGate.sequenceOf(deal, index)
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
    /** Why the room code isn't the one the Players had, until the Hub has seen it. */
    var roomNotice by mutableStateOf<String?>(null)
    /** Something the Hub should know about who joined a Seat, shown with the Seats' connections. */
    var joinNotice by mutableStateOf<String?>(null)
        private set
    var turnReplyNotice by mutableStateOf<String?>(null)
        private set
    /** Hears the relay room's code whenever the room opens, and again if a new room replaces it. */
    var onRelayRoom: ((String) -> Unit)? = null
    var onClosed: (() -> Unit)? = null
    /** The room this table opened, kept to take it back if this device's connection drops. */
    private var relayClaim: RelayLink.RoomClaim? = null
    private var relayReclaims = 0
    private var relayRetryAtMs: Long? = null
    /** The room this table is going back to (empty if a saved one had none), until the relay answers. */
    private var returningToRoom: String? = null
    /** Relay peers watching without a Seat, such as a TV. They get a Spectator's view and can't move. */
    private val spectators = linkedSetOf<String>()

    private data class PendingTurnReplyNotice(
        val seat: Int,
        val dealNumber: Int,
        val actionCount: Int,
        val awaitingChoice: Boolean,
        val message: String
    )
    private var pendingTurnReplyNotice: PendingTurnReplyNotice? = null

    private fun syncTurnReplyNotice() {
        val pending = pendingTurnReplyNotice
        if (pending == null) {
            turnReplyNotice = null
            return
        }
        val stillValid = turnCodeSeatOnTurn() == pending.seat &&
            controller.dealNumber == pending.dealNumber &&
            controller.currentActionCount() == pending.actionCount &&
            (!pending.awaitingChoice || controller.pendingChoiceSeatIndex() == pending.seat)
        if (!stillValid) {
            pendingTurnReplyNotice = null
            turnReplyNotice = null
        } else {
            turnReplyNotice = pending.message
        }
    }

    override fun changed() {
        syncTurnReplyNotice()
        livePlayers = greeted.size
        super.changed()
    }
    private val rtcLinks = linkedMapOf<Int, RtcLink>()
    val rtcOffers = linkedMapOf<Int, String>()

    /** Seat -> identity key of the human who first took it (relay/WebRTC peer id, or turn-code signer). */
    private val seatOwner = linkedMapOf<Int, String>()
    private val seatNames = linkedMapOf<Int, String>()
    private val awaitingFirstJoin = initialConnections.filterValues { !it.isLocal && it.cadence != com.cardgames.core.multiplayer.ConnectionCadence.TURN_BY_TURN }.keys.toMutableSet()
    private var lastDeal = controller.dealNumber
    private var turnSequence = 1
    var handoffNotice by mutableStateOf<String?>(null)
    var showConnections by mutableStateOf(false)
    var learnerOverlay: com.cardgames.core.model.LearnerOverlayConfig = com.cardgames.core.model.LearnerOverlayConfig()
    /** A tutorial's practice game, played with the coach's hints. */
    var coaches: Boolean = false
    /** The Player asked for a hint. It follows the table until they move or close it. */
    var hintAsked by mutableStateOf(false)

    /** Where the Match is kept so that it can go on later; null keeps it nowhere. */
    var savedMatches: SavedMatches? = null
        set(value) {
            field = value
            keepMatch()
        }
    /** True while the Match as it stands is saved, so leaving the table loses nothing. */
    var isSaved by mutableStateOf(false)
        private set

    /** How many Players on other devices are connected right now. */
    private var livePlayers by mutableStateOf(0)

    /** Saves the Match, or drops its saved copy once it is finished. */
    private fun keepMatch() {
        val store = savedMatches ?: return
        isSaved = if (isMatchOver) {
            store.remove(controller.matchId)
            false
        } else {
            val match = controller.exportPausedSnapshot(Browser.nowMs().toLong())
            store.save(if (isNetworked) match.copy(hosted = hostedTable()) else match)
        }
    }

    private fun hostedTable() = HostedTable(
        seats = switcher.currentConnections().map { (seat, kind) ->
            HostedSeat(
                seatIndex = seat,
                connection = kind,
                playerKey = seatOwner[seat].orEmpty(),
                isKeyProven = seat !in unprovenOwners,
                hasJoined = seat !in awaitingFirstJoin,
                isAiHolding = seat in controller.botHeldSeats
            )
        },
        roomCode = relayClaim?.roomCode.orEmpty(),
        hostToken = relayClaim?.token.orEmpty()
    )

    /**
     * Takes [table] up again after its page closed. Each Seat still belongs to the same Player. One who
     * was connected gets the usual hold to come back, and the relay room is taken back under its old code.
     * A direct invite's channel is gone for good, so its Player needs a new invite.
     */
    fun returnTo(table: HostedTable) {
        val now = Browser.nowMs()
        for (saved in table.seats) {
            val seat = saved.seatIndex
            if (saved.playerKey.isNotEmpty()) seatOwner[seat] = saved.playerKey
            if (!saved.isKeyProven) unprovenOwners += seat
            if (saved.isAiHolding) controller.setSeatBotTakeover(seat, true)
            if (saved.hasJoined && awaitingFirstJoin.remove(seat)) handle(switcher.onDisconnected(seat, now))
        }
        turnSequence = controller.turnSequenceHighWaterMark + 1
        // The replayed moves can leave a handoff owed, but one Player alone has nobody to hide a hand from.
        if (localSeats().size == 1) controller.confirmPassAndPlayHandoff()
        showConnections = table.seats.any { it.connection == ConnectionKind.BROWSER_DIRECT_INVITE && it.hasJoined }
        if (table.hostToken.isNotEmpty()) relayClaim = RelayLink.RoomClaim(table.roomCode, table.hostToken)
        returningToRoom = table.roomCode
        if (relayClaim != null || table.seats.any { it.connection == ConnectionKind.RELAY_ROOM_CODE }) ensureRelayRoom()
    }

    override val isNetworked: Boolean
        get() = switcher.currentConnections().values.any { !it.isLocal }

    init {
        applyScreenSeats()
    }

    override val hasTurnsToWaitFor: Boolean
        get() = TurnWatch.hasTurns(preset) &&
            switcher.currentConnections().values.any { it.cadence == com.cardgames.core.multiplayer.ConnectionCadence.LIVE }

    override val waitsForPlayer: Boolean
        get() = !switcher.isPaused && TurnWatch.waitsFor(controller.snapshot(), localSeats())

    /**
     * The table's screen paces the AI Players, but a browser draws nothing on a hidden page. So that the
     * others needn't wait for this Player to come back, the AI Players up next then move at once.
     */
    private fun playAiWhileHidden() {
        if (!hasTurnsToWaitFor || !Browser.isHidden()) return
        var moves = 0
        while (moves++ < MAX_HIDDEN_AI_MOVES && shouldStepAi() && stepAi()) Unit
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

    /**
     * Starts the next Deal from the Hub itself, for a table where no Seat plays on this screen (all
     * turn-code or remote Players), which has no Seat to press Next Deal for.
     */
    fun startNextDealAsHub(): String? {
        if (!controller.isDealComplete()) return "The Deal isn't over yet."
        val seat = controller.seats.firstOrNull { !it.isAi }?.seatIndex ?: 0
        val before = controller.dealNumber
        if (!controller.triggerAction(seat, "NEXT_DEAL:${nonZeroSeed()}")) return "The next Deal can't start yet."
        afterChange(dealChanged = controller.dealNumber != before)
        changed()
        return null
    }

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
        if (reason == null) {
            hintAsked = false
            afterChange(dealChanged = controller.dealNumber != before)
        }
        return reason
    }

    /** A TV that shows this table takes no view from before the one it has, so there every move stands. */
    val canTakeMovesBack: Boolean get() = spectators.isEmpty()

    /** Takes back the Player's last move in a solo game, and what the AI Players did after it. */
    fun undoLastMove() {
        if (!canTakeMovesBack || !controller.undoLastHumanMove()) return
        selectedCardIds = emptySet()
        validationMessage = null
        hintAsked = false
        afterChange(dealChanged = false)
        changed()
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
        playAiWhileHidden()
        relayRetryAtMs?.takeIf { now >= it }?.let { ensureRelayRoom() }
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
        if (seat in unprovenOwners && needsProvenKey(to)) {
            return "${seatName(seat)} joined by direct invite, which doesn't prove their key. Send them a new direct invite, or let someone else take this Seat first."
        }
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

    /** Seats whose Player's key came from a direct invite's greeting, which doesn't prove it. */
    private val unprovenOwners = mutableSetOf<Int>()

    /** Connections that hand a Seat to its Player by key: the room code's signed key exchange, or signed turn codes. */
    private fun needsProvenKey(kind: ConnectionKind): Boolean =
        kind == ConnectionKind.RELAY_ROOM_CODE || kind.cadence == com.cardgames.core.multiplayer.ConnectionCadence.TURN_BY_TURN

    /** Keeps [seat] for the Player whose key is [playerId], before they have joined. */
    fun reserveSeat(seat: Int, playerId: String) {
        seatOwner[seat] = playerId
        keepMatch()
    }

    /** A Player who joined counts under their own key, once it is proven; the rest as on Android. */
    override fun opponentKey(seat: Seat): String {
        val i = seat.seatIndex
        return seatOwner[i]?.takeIf { i !in unprovenOwners } ?: when {
            seat.peerId != "seat-$i" -> seat.peerId
            seat.isAi -> "ai-$i"
            i in localSeats() -> "local-human-$i"
            else -> seat.peerId
        }
    }

    /** True once a Player has joined [seat]; only they get its view until the Hub [releaseSeat]s it. */
    fun hasPlayer(seat: Int): Boolean = seat in seatOwner

    /**
     * Lets someone else take [seat]: the Player who had it is dropped from its connection and the
     * next person to join it becomes its Player. Only the Hub decides this, never a connection change.
     */
    fun releaseSeat(seat: Int) {
        seatOwner.remove(seat) ?: return
        unprovenOwners -= seat
        joinNotice = null
        if (pendingTurnReplyNotice?.seat == seat) pendingTurnReplyNotice = null
        relay.linkFor(seat)?.let { key ->
            // The Seat's link is going: count it as a disconnect (a hold, or the all-away pause) before
            // the binding that lets the disconnect find its Seat is gone.
            if (key in greeted) handle(switcher.onDisconnected(seat, Browser.nowMs()))
            // Tell a room-code Guest its Seat is gone, so it leaves the room and frees its place there.
            if (key.startsWith("relay:")) relayLink?.send(key.removePrefix("relay:"), TableMessage.SeatBotTakeover(controller.matchId, -1, false))
            greeted -= key
            relay.unbind(key)
        }
        rtcLinks.remove(seat)?.close()
        rtcOffers.remove(seat)
        val kind = switcher.currentConnections()[seat]
        if (kind != null && !kind.isLocal) awaitingFirstJoin += seat
        keepMatch()
        changed()
    }

    fun letAiHold(seat: Int, holding: Boolean) {
        // Holding is separate from joining: give the Seat back and it waits for its Player again.
        controller.setSeatBotTakeover(seat, holding)
        keepMatch()
        broadcastViews()
        changed()
    }

    private fun handle(events: List<ConnectionEvent>) {
        // Every live Guest sees a switch's effects (a bot hold lifted, a Seat now local) right away.
        if (events.any { it is ConnectionEvent.SwitchApplied || it is ConnectionEvent.SeatResumed }) {
            try { handleEach(events) } finally { broadcastViews() }
        } else handleEach(events)
    }

    private fun handleEach(events: List<ConnectionEvent>) {
        for (ev in events) when (ev) {
            is ConnectionEvent.SwitchApplied -> {
                // The Seat's old link no longer speaks for it.
                relay.linkFor(ev.seatIndex)?.let { greeted -= it; relay.unbind(it) }
                rtcLinks.remove(ev.seatIndex)?.close()
                rtcOffers.remove(ev.seatIndex)
                // The Seat keeps its Player: on the new connection only the same key gets its view.
                // Giving the Seat to someone else is the Hub's own choice ([releaseSeat]).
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
                // Switching this screen's Seats between Pass-and-Play and Split Table changes how the
                // table is laid out and handed over, which the controller fixes when it's built.
                val mode = playModeFor(switcher.currentConnections())
                if (mode != controller.playMode) rebuildController(controller.exportResyncState(), mode)
                applyScreenSeats()
                keepMatch()
                if (ev.needsPrivacyHandoff) controller.screenSharingSeats = localSeats()
            }
            is ConnectionEvent.HoldExpired -> {
                controller.setSeatBotTakeover(ev.seatIndex, true)
                keepMatch()
                broadcastViews()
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
        rebuildController(renamed, controller.playMode)
    }

    /** Replaces the table with one rebuilt from [state] (same seed and moves) in [mode]. */
    private fun rebuildController(state: TableMessage.ResyncState, mode: PlayMode) {
        val rebuilt = runCatching { TableMatchController.fromResyncState(state, preset, mode) }.getOrNull() ?: return
        rebuilt.localeTag = controller.localeTag
        rebuilt.copyPendingChoicesFrom(controller)
        // Replaying the moves can't know a handoff was already confirmed on this screen; carry it over.
        rebuilt.continueScreenViewFrom(controller, localSeats())
        controller = rebuilt
    }

    private fun seatName(seat: Int) = controller.seats.firstOrNull { it.seatIndex == seat }?.displayName ?: "Seat ${seat + 1}"

    // ---- The next game in the same room -----------------------------------------------------

    /** True once the Match has a winner, not only the Deal. */
    val isMatchOver: Boolean get() = controller.snapshot().isMatchOver

    /** Players on a direct invite, which belongs to this table and can't move to another. */
    val hasDirectGuests: Boolean get() = greeted.any { !it.startsWith("relay:") }

    /** Players here now with the room code, as key and name. They come along to the next game. */
    fun roomPlayers(): List<Pair<String, String>> {
        @Suppress("UNUSED_EXPRESSION") tick
        val here = relayLink?.connectedPeers().orEmpty()
        return relay.linkedSeats().filterKeys { it in greeted && it.startsWith("relay:") }
            .map { (key, seat) -> key.removePrefix("relay:") to seatName(seat) }
            .filter { it.first in here }
    }

    /** Names of the other people who play on this screen. */
    fun otherLocalPlayers(): List<String> = localSeats().sorted().filter { it != 0 }.map(::seatName)

    /** The table that took over this one's room. The room's link still reports here, so it's passed on. */
    private var successor: HubSession? = null
    private fun newest(): HubSession = successor?.newest() ?: this

    /** Relay peers who had joined the table this one follows, until [seatRoomPlayers] gives them Seats. */
    private var arriving: Set<String> = emptySet()

    /** Goes on in [from]'s room with another game: the room code stays good and nobody has to join again. */
    fun takeOverRoom(from: HubSession) {
        arriving = from.greeted.filter { it.startsWith("relay:") }.map { it.removePrefix("relay:") }.toSet()
        spectators += from.spectators
        relayLink = from.relayLink
        relayRoomCode = from.relayRoomCode
        relayClaim = from.relayClaim
        relayRetryAtMs = from.relayRetryAtMs
        returningToRoom = from.returningToRoom
        from.successor = this
        from.relayLink = null
        from.relayRoomCode = null
        from.relayClaim = null
        from.relayRetryAtMs = null
        // Its saved copy would otherwise take the room back from this table.
        from.keepMatch()
    }

    /** Shows this game to everyone who came along with the room; whoever has no Seat in it is let go. */
    fun seatRoomPlayers() {
        val link = relayLink ?: return
        val here = link.connectedPeers()
        spectators.filter { it in here }.forEach { sendView(link, it, SeatViews.SPECTATOR, force = true) }
        for (peer in arriving) {
            if (peer !in here) continue
            val seat = claimSeatFor(link, peer, peer)
            if (seat == null) {
                link.send(peer, TableMessage.SeatBotTakeover(controller.matchId, -1, false))
                continue
            }
            seatOwner.getOrPut(seat) { peer }
            greeted += linkKey(link, peer)
            awaitingFirstJoin -= seat
            handle(switcher.onConnected(seat, Browser.nowMs()))
            sendView(link, peer, seat, force = true)
        }
        arriving = emptySet()
        keepMatch()
        changed()
    }

    /** True while a room-code or direct-invite Seat still waits for its first Player. */
    val waitsForPlayers: Boolean get() = awaitingFirstJoin.isNotEmpty()

    // ---- Live links -------------------------------------------------------------------------

    private val listener: LinkListener = object : LinkListener {
        override fun onPeerConnected(link: PeerLink, peerId: String) {
            successor?.let { return it.newest().listener.onPeerConnected(link, peerId) }
            changed()
        }

        override fun onPeerDisconnected(link: PeerLink, peerId: String) {
            successor?.let { return it.newest().listener.onPeerDisconnected(link, peerId) }
            val linkKey = linkKey(link, peerId)
            if (link is RelayLink) spectators -= peerId
            val seat = relay.seatFor(linkKey) ?: return
            handle(switcher.onDisconnected(seat, Browser.nowMs()))
            // A Player who comes back greets again, and that greeting reports them connected (it keeps the
            // Seat's owner). Until then the link sends no moves.
            greeted -= linkKey
            // A direct invite's channel can't be reused: retire it so Connections offers a fresh one.
            if (link is RtcLink) retireRtcInvite(seat, link)
            changed()
        }

        override fun onMessage(link: PeerLink, peerId: String, message: TableMessage) {
            newest().onLinkMessage(link, peerId, message)
        }

        override fun onStatus(link: PeerLink, status: String) {
            newest().changed()
        }
    }

    private fun linkKey(link: PeerLink, peerId: String) = if (link is RelayLink) "relay:$peerId" else link.linkId

    /** Opens the shared relay room the first time any Seat uses a room code. */
    fun ensureRelayRoom() {
        if (relayLink?.isOpen == true || relayLink != null && relayRoomCode == null && relayError == null) return
        relayError = null
        relayRetryAtMs = null
        val link = RelayLink(WebPrefs.relayUrl, profile, listener)
        relayLink = link
        link.host(
            maxPeers = relayRoomCapacity(),
            onRoom = { newest().onRoomOpened(link, it) },
            onError = { newest().onRoomFailed(link, it) },
            reclaim = relayClaim
        )
    }

    private fun onRoomOpened(link: RelayLink, code: String) {
        relayRoomCode = code
        relayReclaims = 0
        relayClaim = link.claim
        keepMatch()
        returningToRoom?.takeIf { it != code }?.let {
            roomNotice = "The old room has closed. Send everyone this new room code."
            showConnections = true
        }
        returningToRoom = null
        onRelayRoom?.invoke(code)
        changed()
    }

    private fun onRoomFailed(link: RelayLink, error: String) {
        // The room is open still: the relay only refused one message.
        if (link.isOpen) return
        relayError = error
        // Whoever has this code has to hear about it if the relay no longer has the room.
        relayRoomCode?.let { returningToRoom = it }
        relayRoomCode = null
        // A link that failed to open a room is closed, not just dropped.
        if (relayLink === link) {
            link.close()
            relayLink = null
            // The phone slept or changed network: take the same room back, so nobody needs a new code.
            // A relay that hasn't noticed the drop refuses for a while; then a new room replaces it.
            if (relayClaim != null) {
                if (RelayLink.isRoomGone(error) || ++relayReclaims > MAX_RECLAIMS) relayClaim = null
                relayRetryAtMs = Browser.nowMs() + RECLAIM_RETRY_MS
            }
        }
        changed()
    }

    /**
     * Room size: the Hub plus every human Seat, since any of them may switch to the room code
     * mid-match, plus places for [MAX_SPECTATORS], plus one spare: a Player the Hub let go leaves the
     * room a moment after the notice, and whoever takes their Seat may join before that. Joining guests
     * also retry a full room. The room goes on to the table's next game, which may have more Seats,
     * so it is never smaller than [MIN_ROOM].
     */
    private fun relayRoomCapacity(): Int = (switcher.currentConnections().size + 2 + MAX_SPECTATORS).coerceIn(MIN_ROOM, 32)

    fun relaySafetyCode(seat: Int): String? {
        val owner = seatOwner[seat] ?: return null
        return relayLink?.safetyCodeFor(owner)
    }

    fun createRtcInvite(seat: Int) {
        rtcLinks.remove(seat)?.close()
        rtcOffers.remove(seat)
        val link = RtcLink.createOffer(listener) { l, offer ->
            // A replaced invite's late offer must not be shown: its reply wouldn't match the current one.
            if (rtcLinks[seat] !== l) return@createOffer
            if (offer != null) rtcOffers[seat] = offer
            else relayError = "This browser couldn't create a WebRTC invite"
            changed()
        }
        // ICE failed or the reply never opened a channel: let the Hub make a new invite.
        link.onAttemptFailed = {
            retireRtcInvite(seat, link)
            relayError = "The direct invite couldn't connect. Create a new invite and try again."
            changed()
        }
        rtcLinks[seat] = link
        relay.bind(link.linkId, seat)
    }

    /** Drops [seat]'s direct invite [link] (if it is still the current one), so a new one can be made. */
    private fun retireRtcInvite(seat: Int, link: RtcLink) {
        greeted -= link.linkId
        if (rtcLinks[seat] !== link) return
        rtcLinks.remove(seat)
        rtcOffers.remove(seat)
        link.close()
    }

    fun completeRtcInvite(seat: Int, answer: String, onResult: (Boolean) -> Unit) {
        val link = rtcLinks[seat] ?: return onResult(false)
        link.completeWithAnswer(answer, onResult)
    }

    private fun onLinkMessage(link: PeerLink, peerId: String, message: TableMessage) {
        val key = linkKey(link, peerId)
        when (message) {
            is TableMessage.PeerHello -> {
                if (message.isSpectator && link is RelayLink && relay.seatFor(key) == null) {
                    if (peerId !in spectators && spectators.size >= MAX_SPECTATORS) {
                        link.send(peerId, TableMessage.SeatBotTakeover(controller.matchId, -1, false))
                        return
                    }
                    spectators += peerId
                    sendView(link, peerId, SeatViews.SPECTATOR, force = true)
                    return
                }
                val seat = relay.seatFor(key) ?: claimSeatFor(link, peerId, message.peerId) ?: run {
                    link.send(peerId, TableMessage.SeatBotTakeover(controller.matchId, -1, false))
                    return
                }
                if (key in greeted) {
                    // A link names its Player once, when the Hub admits it; a later greeting can't
                    // change who owns the Seat. It only asks for the view again.
                    sendView(link, peerId, seat, force = true)
                    return
                }
                if (link is RtcLink) {
                    // A direct invite is the Hub's own choice of who plays the Seat: it made the invite
                    // for this Seat and pasted this answer back. Whoever answered is now its Player.
                    val previous = seatOwner[seat]
                    // Said even when the claimed key matches: a greeting can claim any key.
                    if (previous != null) {
                        joinNotice = "${seatName(seat)}'s Seat is now played by whoever answered its direct invite."
                    }
                    link.remotePeerId = message.peerId
                    seatOwner[seat] = message.peerId
                    // That key is only claimed: nothing proved the answerer holds it. It labels the
                    // Seat's views, but never lets anyone take the Seat on another connection.
                    unprovenOwners += seat
                    // A switch queued before this answer, to a connection that hands the Seat over by key,
                    // can't go ahead on a claimed key: it is cancelled before it changes anything.
                    switcher.pendingSwitchFor(seat)?.takeIf { needsProvenKey(it) }?.let { to ->
                        switcher.cancelPending(seat, Browser.nowMs())
                        joinNotice = "${seatName(seat)}'s switch to ${to.label} was cancelled: a direct invite doesn't prove who they are. Send them a new invite, or let someone else take this Seat first."
                    }
                } else {
                    seatOwner.getOrPut(seat) { message.peerId }
                }
                greeted += key
                renameSeat(seat, message.displayName)
                awaitingFirstJoin -= seat
                handle(switcher.onConnected(seat, Browser.nowMs()))
                keepMatch()
                sendView(link, peerId, seat, force = true)
                changed()
            }
            // Moves and views only for a link that has greeted the Hub: a direct invite's channel is
            // bound to its Seat when the invite is made, before anyone has answered it.
            is TableMessage.SeatMove -> if (key in greeted) acceptRemoteMove(key, link, peerId, message)
            is TableMessage.Callout -> if (key in greeted) relay.seatFor(key)?.let { seat ->
                // The link says whose callout it is, whichever Seat the message names.
                val heard = message.copy(seatIndex = seat)
                if (showCallout(heard, TableCallouts.HUB_GAP_MS)) passOn(heard)
            }
            is TableMessage.ResyncRequest -> {
                val seat = relay.seatFor(key)
                when {
                    seat == null -> if (link is RelayLink && peerId in spectators) sendView(link, peerId, SeatViews.SPECTATOR, force = true)
                    key in greeted -> sendView(link, peerId, seat, force = true)
                    // An Android Guest whose connection dropped asks for the table instead of greeting again.
                    link is RelayLink && seatOwner[seat] == peerId ->
                        onLinkMessage(link, peerId, TableMessage.PeerHello(link.roomCode, peerId, message.displayName))
                }
            }
            // An Android Guest lets an AI play their own Seat, or takes it back.
            is TableMessage.SeatBotTakeover -> if (key in greeted && message.matchId == controller.matchId) {
                relay.seatFor(key)?.takeIf { it == message.seatIndex }?.let { letAiHold(it, message.botHolding) }
            }
            else -> Unit
        }
    }

    /** A relay guest takes the Seat that already belongs to their key, else the next free room-code Seat. */
    private fun claimSeatFor(link: PeerLink, transportPeer: String, helloPeerId: String): Int? {
        if (link !is RelayLink || transportPeer != helloPeerId) return null
        val relaySeats = switcher.currentConnections().filterValues { it == ConnectionKind.RELAY_ROOM_CODE }.keys.sorted()
        val seat = relaySeats.firstOrNull { seatOwner[it] == helloPeerId && it !in unprovenOwners }
            ?: relaySeats.firstOrNull { it !in seatOwner && relay.linkFor(it) == null }
            ?: return null
        relay.bind(linkKey(link, transportPeer), seat)
        return seat
    }

    private fun acceptRemoteMove(key: String, link: PeerLink, peerId: String, move: TableMessage.SeatMove) {
        if (move.matchId != controller.matchId || switcher.isPaused) return
        val outcome = relay.acceptFromLink(key, move.seatIndex, move.encodedAction)
        if (outcome is HubRelay.Outcome.Rejected) return
        // A guest may start the next Deal only once this one is over, and only from the position it
        // saw end, so a stale request can't skip a later Deal.
        when (RemoteMoveGate.check(controller, move.seatIndex, move.encodedAction, move.sequenceNumber)) {
            // A refused move still answers with the current view, so the Guest's mirror stops waiting.
            RemoteMoveGate.Verdict.IGNORE, RemoteMoveGate.Verdict.RESYNC -> {
                relay.seatFor(key)?.let { sendView(link, peerId, it, force = true) }
                return
            }
            RemoteMoveGate.Verdict.APPLY -> Unit
        }
        val before = controller.dealNumber
        // The Hub shuffles the next Deal itself: a Guest that chose the shuffle would know every hand.
        // The gate accepted this parse, so the engine runs exactly what was checked.
        val parsed = RemoteMoveGate.parse(move.encodedAction) ?: return
        val action = parsed.forHub(hubSeed = nonZeroSeed())
        val ok = controller.applySerializedAction(action)
        if (!ok) {
            // The Guest waits for an answer before it can move again.
            relay.seatFor(key)?.let { sendView(link, peerId, it, force = true) }
            return
        }
        afterChange(dealChanged = controller.dealNumber != before)
        playAiWhileHidden()
        changed()
    }

    private fun afterChange(dealChanged: Boolean) {
        keepMatch()
        if (dealChanged || controller.dealNumber != lastDeal) {
            lastDeal = controller.dealNumber
            handle(switcher.onDealBoundary(Browser.nowMs()))
            syncTurnReplyNotice()
            broadcastViews()
            return
        }
        // Switches that reached their Safe Point apply first, so the views sent show them.
        applyReachedSafePoints(Browser.nowMs())
        syncTurnReplyNotice()
        broadcastViews()
    }

    /** Links (by [linkKey]) whose Player has greeted the Hub; only they get views and send moves. */
    private val greeted = mutableSetOf<String>()

    private fun forEachLinkedPeer(block: (PeerLink, String, Int) -> Unit) {
        for ((key, seat) in relay.linkedSeats()) {
            if (key !in greeted) continue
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

    override val canCallOut: Boolean get() = !isTableOnly

    /** To every other device at the table, Spectators included. */
    override fun passOn(callout: TableMessage.Callout) {
        forEachLinkedPeer { link, peer, seat -> if (seat != callout.seatIndex) link.send(peer, callout) }
        relayLink?.let { link -> spectators.forEach { link.send(it, callout) } }
    }

    /** Every linked Guest gets a fresh Seat View of its own Seat, if it changed. */
    private fun broadcastViews() {
        forEachLinkedPeer { link, peer, seat -> sendView(link, peer, seat) }
        relayLink?.let { link -> spectators.forEach { sendView(link, it, SeatViews.SPECTATOR) } }
    }

    /** Hash of the last Seat View sent on each link, so an unchanged view isn't sent again. */
    private val lastViews = mutableMapOf<String, Int>()

    /**
     * A Guest's table is a Seat View of its own Seat: its hand and what's face up, never the deal
     * seed or the moves, so it can't work out the other hands. The Guest learns which Seat is theirs
     * because only that Seat carries their key.
     */
    private fun viewFor(seat: Int, ownerKey: String): TableMessage.SeatView =
        SeatViews.forSeat(controller, seat, ownerKey)

    private fun sendView(link: PeerLink, peer: String, seat: Int, force: Boolean = false) {
        val view = if (seat == SeatViews.SPECTATOR) SeatViews.forSeat(controller, seat)
        else viewFor(seat, seatOwner[seat] ?: (if (link is RtcLink) link.remotePeerId else peer))
        val key = (view.view.contentHashCode() * 31 + view.position) * 31 + view.dealNumber
        val linkKey = "${link.linkId}:$peer"
        if (!force && lastViews[linkKey] == key) return
        lastViews[linkKey] = key
        link.send(peer, view)
    }

    // ---- Turn codes (Messenger, QR scan, NFC tap) -------------------------------------------

    /**
     * A signed turn code for the turn-code Seat that's on turn, or null if none is. It carries that
     * Seat's view only: the Guest sees their hand and what's face up, never the other hands.
     */
    fun buildTurnCode(): String? {
        val seat = turnCodeSeatOnTurn() ?: return null
        val summary = if (controller.pendingChoiceSeatIndex() == seat) {
            "Finish your choice: ${seatName(seat)}"
        } else {
            "Your turn: ${seatName(seat)}"
        }
        val packet = MessageTurnCodec.createViewPacket(
            view = SeatViews.forSeat(controller, seat, logLines = SeatViews.TURN_CODE_LOG_LINES, shareKeys = false),
            presetId = controller.preset.id,
            profile = profile,
            turnSequence = turnSequence,
            lastActionSummary = summary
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
        val seat = turnCodeSeatOnTurn() ?: return "No turn-code Player is on turn right now."
        val known = seatOwner[seat]
        if (known != null && known != packet.senderPeerId) return "That reply was signed by someone other than ${seatName(seat)}."
        // All or nothing: a bad move part-way through leaves this table as it was.
        val result = SeatViews.applyReply(controller, packet, seat)
        if (result.controller !== controller) {
            controller = result.controller
            changed()
        }
        result.error?.let { return it }
        seatOwner.getOrPut(seat) { packet.senderPeerId }
        renameSeat(seat, packet.senderName)
        turnSequence = maxOf(turnSequence + 1, packet.turnSequence + 1)
        pendingTurnReplyNotice = when {
            result.awaitingChoice -> PendingTurnReplyNotice(
                seat = seat,
                dealNumber = controller.dealNumber,
                actionCount = controller.currentActionCount(),
                awaitingChoice = true,
                message = "${seatName(seat)} needs a follow-up choice — send them a fresh turn code."
            )
            !result.turnCompleted -> PendingTurnReplyNotice(
                seat = seat,
                dealNumber = controller.dealNumber,
                actionCount = controller.currentActionCount(),
                awaitingChoice = false,
                message = "${seatName(seat)} still has a move to make — send them a fresh turn code."
            )
            else -> null
        }
        syncTurnReplyNotice()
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

    private fun otherPlayers(): Int = switcher.currentConnections().filterValues { !it.isLocal }.keys.count(::hasPlayer)

    /** A saved game with nobody else connected, or a finished one that nobody else is at, has nothing to lose. */
    override val asksBeforeLeaving: Boolean
        get() = if (isSaved) livePlayers > 0 else !isMatchOver || otherPlayers() > 0

    override fun leavingMeans(): String {
        if (isSaved) {
            return if (livePlayers <= 1) "You're hosting, so the game stops for the other player until you come back. It's saved under Continue Playing."
            else "You're hosting, so the game stops for the $livePlayers other players until you come back. It's saved under Continue Playing."
        }
        val others = otherPlayers()
        return when (others) {
            0 -> "This game isn't saved, so leaving ends it."
            1 -> "You're hosting, so leaving ends this game for the other player too. It isn't saved."
            else -> "You're hosting, so leaving ends this game for the $others other players too. It isn't saved."
        }
    }

    override fun close() {
        onClosed?.invoke()
        relayLink?.close()
        rtcLinks.values.forEach { it.close() }
    }

    companion object {
        private const val MAX_SPECTATORS = 2
        private const val MIN_ROOM = 16
        /** Enough for every AI Player to move a few times; [onTick] goes on from there. */
        private const val MAX_HIDDEN_AI_MOVES = 60
        /** Tries to take a dropped room back, [RECLAIM_RETRY_MS] apart, before opening a new one. */
        private const val MAX_RECLAIMS = 5
        private const val RECLAIM_RETRY_MS = 3_000L

        fun playModeFor(connections: Map<Int, ConnectionKind>): PlayMode {
            val local = connections.values.filter { it.isLocal }
            return when {
                // One Player alone on this screen has nobody to split it with.
                local.size >= 2 && local.all { it == ConnectionKind.SPLIT_TABLE } -> PlayMode.SPLIT_TABLE
                local.size >= 2 -> PlayMode.PASS_AND_PLAY
                connections.values.any { !it.isLocal } -> PlayMode.PASS_AND_PLAY
                else -> PlayMode.SOLO_AI
            }
        }
    }
}

/**
 * A Seat played from this browser over a Live Connection to someone else's Hub. The table follows
 * the Hub's Seat Views: this browser sees its own hand and what's face up, and sends its moves to
 * the Hub, which plays them and answers with a new view.
 */
class GuestSession(
    profile: PlayerProfile,
    private val link: PeerLink,
    private var hubPeerId: String,
    first: TableMessage.SeatView
) : TableSession(profile) {
    override var controller: TableMatchController = SeatViews.guestTable(null, first, PlayMode.WEBRTC_P2P)
    private var mySeat = first.seatIndex
    var connected by mutableStateOf(true)
        private set

    override val isNetworked: Boolean get() = true
    override val forceViewer: Boolean get() = true
    override fun viewerSeat(): Int = mySeat
    override val hasTurnsToWaitFor: Boolean get() = !released && TurnWatch.hasTurns(controller.preset)
    override val waitsForPlayer: Boolean get() = connected && TurnWatch.waitsFor(controller.snapshot(), setOf(mySeat))

    /** The Hub plays timed-out turns; this browser only shows the clock. */
    override fun submitLocal(seat: Int, apply: () -> String?): String? {
        if (seat != mySeat) return "You can only move for your own Seat."
        if (!connected) return "Reconnecting to the host…"
        val deal = controller.dealNumber
        val before = controller.currentActionCount()
        val reason = apply()
        if (reason != null) return reason
        val history = controller.currentActionHistory()
        for (i in before until history.size) {
            link.send(hubPeerId, TableMessage.SeatMove(controller.matchId, sequenceOf(deal, i), mySeat, history[i]))
        }
        return null
    }

    override fun callOut(callout: QuickCallout) {
        if (connected) super.callOut(callout)
    }

    override fun passOn(callout: TableMessage.Callout) = link.send(hubPeerId, callout)

    fun onMessage(message: TableMessage) {
        when (message) {
            is TableMessage.Callout -> showCallout(message, gapMs = 0)
            is TableMessage.SeatView -> {
                val current = controller
                val sameTable = current.dealNumber == message.dealNumber && current.seatViewPosition == message.position
                val next = runCatching { SeatViews.guestTable(current, message, PlayMode.WEBRTC_P2P) }.getOrNull() ?: return
                if (next !== current) selectedCardIds = emptySet()
                // Cards that come back after a move say why; the note goes once the table moves on, not with a second copy of it.
                val refused = GameplayLocalization.hint("moveNotLegal", next.localeTag)
                if (next.moveRefused) validationMessage = refused
                else if (validationMessage == refused && !sameTable) validationMessage = null
                controller = next
                mySeat = message.seatIndex
                // The host's phone is back in the same room, and the Seat is still ours.
                if (!connected) {
                    connected = true
                    banner = null
                }
                changed()
            }
            is TableMessage.SeatBotTakeover -> if (message.seatIndex == -1) {
                // The Hub gave this Seat to someone else: leave, so the room has a place for them.
                banner = "The host gave your Seat to someone else."
                released = true
                connected = false
                link.close()
                changed()
            }
            else -> Unit
        }
    }

    /** The table moved to another Hub, [peerId]. Its answer also settles a move the old one never got. */
    fun followHub(peerId: String) {
        hubPeerId = peerId
        if (!connected) banner = null
        connected = true
        link.send(peerId, TableMessage.ResyncRequest(controller.matchId, profile.publicKeyHex, profile.displayName))
        changed()
    }

    /** The Hub gave this Seat to someone else; a later disconnect is that, not a lost connection. */
    var released = false
        private set

    fun onDisconnected() {
        if (released) return
        connected = false
        banner = link.lostNotice
        changed()
    }

    /** Says how it's going while the host can't be reached. */
    fun showWhileAway(status: String) {
        if (connected || released) return
        banner = status
        changed()
    }

    /** The room this table is in, or null without one: a direct invite or a Bluetooth table. */
    val roomCode: String? get() = (link as? RelayLink)?.roomCode?.takeIf { it.isNotBlank() }

    /** The code to compare out loud with the host, on a room-code table. */
    val safetyCode: String? get() = (link as? RelayLink)?.safetyCodeFor(hubPeerId)

    override fun leavingMeans(): String = roomCode?.let {
        "The game goes on without you. Your Seat is held for a minute, and room code $it brings you back."
    } ?: link.leavingNotice

    override fun close() = link.close()
}

/**
 * One turn played from a turn code: the table is the Hub's view of this Guest's Seat, and the reply
 * code carries the move made on it back to the Hub. A turn that needs more than one move (say, a
 * choice after a play) takes another exchange: the Hub's next code asks for it.
 */
class TurnGuestSession(
    profile: PlayerProfile,
    val packet: MessageTurnCodec.TurnPacket
) : TableSession(profile) {
    override var controller: TableMatchController =
        SeatViews.guestTable(null, requireNotNull(packet.seatView()) { "That's a reply, not a turn" }, PlayMode.SMS_MMS_RCS)
    val mySeat: Int = packet.seatIndex

    override val forceViewer: Boolean get() = true
    override fun viewerSeat(): Int = mySeat

    /** A turn code carries a turn and nothing else. */
    override val canCallOut: Boolean get() = false

    /** A turn from a turn code is played whenever it's opened: no clock. */
    override fun timerApplies(seat: Int): Boolean = false

    override fun leavingMeans(): String =
        if (turnFinished) "Send the reply code to the host before you leave, or your turn is lost."
        else "You can open the same turn code again to play this turn."

    val turnFinished: Boolean get() = SeatViews.pendingMoves(controller).isNotEmpty()

    /** Classification of whether the queued reply needs another turn-code round-trip from the Hub. */
    val replyStatus: TableMatchController.MirrorReplyStatus get() = controller.pendingMirrorReplyStatus()

    /** True when the queued reply definitely needs another turn-code round-trip from the Hub (e.g., pending choice or cancel). */
    val replyAwaitsFollowUp: Boolean get() = replyStatus == TableMatchController.MirrorReplyStatus.AWAITS_FOLLOW_UP

    override fun submitLocal(seat: Int, apply: () -> String?): String? {
        if (seat != mySeat) return "You can only move for your own Seat."
        if (turnFinished) {
            return when (replyStatus) {
                TableMatchController.MirrorReplyStatus.AWAITS_FOLLOW_UP ->
                    "Send this reply code back and open the host's next code to finish your turn."
                TableMatchController.MirrorReplyStatus.UNKNOWN ->
                    "Reply ready. Send the reply code back to the host."
                TableMatchController.MirrorReplyStatus.TURN_DONE ->
                    "Your turn is done. Send the reply code back."
            }
        }
        return apply()
    }

    fun replyCode(): String {
        val summary = if (replyAwaitsFollowUp) {
            "${profile.displayName} sent a choice step"
        } else {
            "${profile.displayName} played"
        }
        val reply = MessageTurnCodec.createReplyPacket(
            matchId = packet.matchId,
            presetId = packet.presetId,
            dealNumber = packet.dealNumber,
            position = packet.position,
            seatIndex = mySeat,
            actions = SeatViews.pendingMoves(controller),
            profile = profile,
            turnSequence = packet.turnSequence + 1,
            lastActionSummary = summary
        )
        return MessageTurnCodec.encode(reply)
    }
}
