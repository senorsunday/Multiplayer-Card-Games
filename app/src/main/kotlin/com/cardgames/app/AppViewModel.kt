package com.cardgames.app

import com.cardgames.core.multiplayer.ConnectionCadence
import com.cardgames.core.multiplayer.HubHandover
import com.cardgames.core.multiplayer.RemoteMoveGate
import com.cardgames.core.multiplayer.SeatViews
import com.cardgames.core.multiplayer.TurnWatch
import android.content.Context
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.cardgames.app.data.AppPersistenceGateway
import com.cardgames.app.data.CardBackPattern
import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.data.TableFeltTheme
import com.cardgames.app.data.UiPreferences
import com.cardgames.app.network.*
import com.cardgames.app.ui.AppStringsCatalog
import com.cardgames.core.catalog.AppLocaleOption
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.FamilyRegistry
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.protocol.SeatViewCodec
import com.cardgames.core.protocol.MessageTurnCodec
import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.storage.DealReplayRecord
import com.cardgames.core.storage.LocalMatchOutcome
import com.cardgames.core.storage.LocalStatsSnapshot
import com.cardgames.core.storage.PausedMatchSnapshot
import com.cardgames.core.table.QuickCallout
import com.cardgames.core.table.ShownCallout
import com.cardgames.core.table.TableCallouts
import com.cardgames.core.table.toggleSelection
import com.cardgames.core.tutorial.TutorialSessionController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

sealed class AppScreen {
    object Home : AppScreen()
    object ProfileAndSettings : AppScreen()
    object GlossaryIndex : AppScreen()
    data class GlossaryDetail(val entryId: String) : AppScreen()
    /** The Player's own games and the kinds to build new ones from. */
    object GameBuilder : AppScreen()
    data class GameEditor(val game: Ruleset) : AppScreen()
    data class Tutorial(val preset: PresetMetadata, val ruleset: Ruleset) : AppScreen()
    data class Lobby(
        val preset: PresetMetadata,
        val ruleset: Ruleset,
        val initialPlayMode: PlayMode? = null,
        /** Seats to start with (e.g. the Game Night player count); null uses the preset's default. */
        val initialSeatCount: Int? = null
    ) : AppScreen()
    data class ActiveTable(
        val controller: TableMatchController,
        val coachMode: Boolean = false,
        val recommendedOverlay: LearnerOverlayConfig? = null,
        val isNetworked: Boolean = false
    ) : AppScreen()
}

/** What happens to a table when this device leaves it. */
enum class LeavingMeans {
    /** Someone else hosts: the game goes on without this Player. */
    OTHERS_PLAY_ON,
    /** Someone else hosts by turn code: this device keeps nothing until their next code. */
    WAIT_FOR_TURN_CODE,
    /** This device hosts: the table closes for everyone, and is saved here. */
    CLOSES_AND_SAVES,
    /** This device hosts a finished game: the table closes for everyone, and there is nothing to save. */
    CLOSES_FINISHED,
    /** This device hosts a table that can't be saved. */
    CLOSES_UNSAVED
}

/** Why a table with Players on other devices can't go on for now. */
enum class TableTrouble {
    /** This device's own link is down and being opened again. */
    RECONNECTING,
    /** A Guest's link is gone; they have to join again. */
    LINK_LOST,
    /** The host's device can't be reached. */
    HOST_AWAY,
    /** This device hosts, but no room is open for the others. */
    NOBODY_CONNECTED
}

/** A question to answer before leaving the table [matchId]. */
data class LeavePrompt(val matchId: String, val means: LeavingMeans, val otherPlayers: Int = 0)

/**
 * Whether the Turn Timer counts down for the Seat on turn. AI, bot-held, turn-code and waiting
 * Seats never run it; the countdown and its expiry share this one condition.
 */
fun isTurnTimerEligible(
    snap: com.cardgames.core.engine.TableUiSnapshot,
    seatConnections: SeatConnectionsView?,
    /** Players whose link dropped: their Seat waits out the reconnect grace without a countdown. */
    disconnectedPeerIds: Set<String> = emptySet()
): Boolean {
    val timer = snap.ruleset.turnTimer
    val seat = snap.seats.firstOrNull { it.seatIndex == snap.activeSeatIndex } ?: return false
    return timer.enabled &&
        !snap.dealComplete &&
        snap.awaitingPrivacyHandoffForSeat == null &&
        !seat.isAi &&
        seat.seatIndex !in snap.botHeldSeats &&
        seat.seatIndex !in seatConnections?.turnCodeSeats.orEmpty() &&
        seat.seatIndex !in seatConnections?.waitingSeats.orEmpty() &&
        seat.peerId !in disconnectedPeerIds
}

/** One join attempt's result: connected ([error] null) or failed. */
/** How join [attempt] ended: joined ([error] null), failed, or [cancelled] when a later host or join superseded it. */
data class JoinOutcome(val attempt: Long, val error: String?, val cancelled: Boolean = false)

/** Someone else's table this device just left, kept so its Player can go straight back. */
data class LeftTable(val roomCode: String, val presetId: String, val asSpectator: Boolean)

/** A mixed table's per-player connections, as the Hub's Seat Connections dialog shows them. */
data class SeatConnectionsView(
    val connections: Map<Int, com.cardgames.core.multiplayer.ConnectionKind>,
    val pending: Map<Int, com.cardgames.core.multiplayer.ConnectionKind> = emptyMap(),
    val statuses: Map<Int, String> = emptyMap(),
    val choices: List<com.cardgames.core.multiplayer.ConnectionKind> = emptyList(),
    /** How a Player joins their Seat (room code, Wi-Fi address, browser link). */
    val joinInfo: Map<Int, String> = emptyMap(),
    val turnCodeSeats: Set<Int> = emptySet(),
    val localSeats: Set<Int> = emptySet(),
    /** Live Seats whose Player hasn't joined yet; the table waits for them unless an AI holds the Seat. */
    val waitingSeats: Set<Int> = emptySet(),
    /** Waiting Seats that still belong to a Player; only the Hub can let someone else take one. */
    val ownedWaitingSeats: Set<Int> = emptySet(),
    /** Seats whose connection couldn't start on the Hub (say, a permission was missing); the Hub can retry. */
    val failedSeats: Set<Int> = emptySet()
)

/**
 * A signed turn code from a key this table doesn't know for that Player: usually their device was
 * restored from backup or reinstalled, which makes a new signing key. Nothing changes until the
 * person on this device checks the new key with that Player and accepts it.
 */
/** How an external turn code's signer compares with the keys this device already trusts for its Match. */
enum class ExternalTurnSigner { UNSIGNED, BAD_SIGNATURE, KNOWN_KEY, FIRST_CONTACT, CHANGED_KEY }

data class PendingKeyChange(
    val matchId: String,
    val displayName: String,
    val oldKey: String,
    val newKey: String,
    /** The Seat whose key changes; null when it is the Hub's key that changed. */
    val seatIndex: Int?,
    val packet: MessageTurnCodec.TurnPacket,
    val targetMode: PlayMode
) {
    /** What both Players compare: the start of the device ID shown in Profile. */
    val newKeyCode: String get() = newKey.take(16)
}

data class AppUiState(
    val profile: PlayerProfile,
    val favorites: Set<String> = emptySet(),
    val customGameNames: Map<String, String> = emptyMap(),
    val savedRulesets: List<Ruleset> = emptyList(),
    val pausedMatches: List<PausedMatchSnapshot> = emptyList(),
    val dealHistory: List<DealReplayRecord> = emptyList(),
    val stats: LocalStatsSnapshot = LocalStatsSnapshot(),
    val uiPrefs: UiPreferences = UiPreferences(),
    val networkSettings: NetworkSettings = NetworkSettings(),
    val systemLocaleTag: String = Locale.getDefault().toLanguageTag(),
    val showLanguageDialog: Boolean = false,
    val screen: AppScreen = AppScreen.Home,
    val activeTab: HomeTab = HomeTab.PLAY,
    val browseFilter: BrowseFilterState = BrowseFilterState(),
    val discoveredLobbies: List<DiscoveredLobby> = emptyList(),
    val isScanningLobbies: Boolean = false,
    val lobbyChannelFilter: TransportChannelKind? = null,
    val lobbyChannelStatuses: Map<TransportChannelKind, String> = emptyMap(),
    val tableTick: Int = 0,
    val selectedCardIds: Set<Int> = emptySet(),
    /** What Players have just called out; [TableCallouts.at] keeps one table's from showing at another. */
    val callouts: TableCallouts = TableCallouts(),
    val tableValidationMessage: String? = null,
    /** Set while the Player is asked whether to leave a table other people are at. */
    val leavePrompt: LeavePrompt? = null,
    val pendingPauseEviction: PausedMatchSnapshot? = null,
    val pausedMatchRestoreError: String? = null,
    val roomState: MultiplayerRoomState = MultiplayerRoomState(),
    /** The code to compare with each connected device, by peer ID; see [com.cardgames.app.network.safetyCodesToCompare]. */
    val safetyCodes: Map<String, String> = emptyMap(),
    /** The table to offer a way back to while no room is open; null when there is none. */
    val leftTable: LeftTable? = null,
    val pendingInviteNotice: String? = null,
    val pendingKeyChange: PendingKeyChange? = null,
    val showJoinDialog: Boolean = false,
    val joinInput: String = "",
    val joinTransportKind: TransportChannelKind = TransportChannelKind.INTERNET_WEBRTC,
    val joinError: String? = null,
    val joinAsSpectator: Boolean = false,
    /** The join the join form is waiting on: it stays open, showing "Connecting", until this attempt ends. */
    val joiningAttempt: Long? = null,
    val soloHintAsked: Boolean = false,
    // Extended multiplayer state (USB Direct, Local Wi-Fi Web Host, Direct LAN, Async Turn Sync)
    val webHostRunning: Boolean = false,
    val webHostUrl: String = "",
    val webHostUrls: List<String> = emptyList(),
    val webHostPin: String = "",
    val webHostPlayers: Map<Int, String> = emptyMap(),
    /** Whether a copy of the browser version is kept on this device for the Wi-Fi Browser Host to serve. */
    val offlineWebBuild: OfflineWebBuildStatus = OfflineWebBuildStatus(),
    val usbDirectIp: String = "",
    val usbDirectPort: Int = UsbDirectTransport.DEFAULT_USB_TCP_PORT,
    val usbDirectStatus: String = "",
    val activeLanHostDisplay: String = "",
    val activeLanHostIp: String = "",
    val activeLanHostPort: Int = 0,
    val activeSyncMode: PlayMode? = null,
    val lastTurnMessageCode: String? = null,
    val lastTurnShareText: String? = null,
    val pendingTurnSyncPrompt: Boolean = false,
    /** Set while this device hosts a table where each Player has their own connection. */
    val seatConnections: SeatConnectionsView? = null,
    val permissionNotice: String? = null,
    /** Which same-room radios this device can use; options for the others are hidden. */
    val radios: LocalRadios = LocalRadios(),
    /** A failed local save or erase that the player must know about (shown as a dialog). */
    val storageNotice: String? = null,
    /** How the latest finished join attempt ended (see [AppViewModel.latestJoinAttempt]). */
    val joinOutcome: JoinOutcome? = null
) {
    val detectedSystemLocale: AppLocaleOption
        get() = CatalogLocalizationRegistry.resolveEffectiveLocale(
            preferredTag = CatalogLocalizationRegistry.SYSTEM_LOCALE_TAG,
            systemLocaleTag = systemLocaleTag
        )

    val effectiveLocale: AppLocaleOption
        get() = CatalogLocalizationRegistry.resolveEffectiveLocale(
            preferredTag = uiPrefs.languageTag,
            systemLocaleTag = systemLocaleTag
        )
}

/**
 * Abstraction for creating and shutting down live P2P transports (WebRTC, LAN NSD+TCP, Nearby Connections,
 * Direct USB Cable) so [AppViewModel] works identically on Android devices and in deterministic JVM unit tests.
 */
interface LiveTransportFactory {
    fun hostTransport(
        kind: TransportChannelKind,
        profile: PlayerProfile,
        settings: NetworkSettings,
        starTopology: Boolean,
        maxPeers: Int,
        isPublic: Boolean = false,
        presetId: String? = null,
        roomCode: String? = null,
        onRoomReady: (roomCode: String?) -> Unit,
        onError: (String) -> Unit
    ): PeerTransport?

    fun joinTransport(
        kind: TransportChannelKind,
        roomCode: String,
        profile: PlayerProfile,
        settings: NetworkSettings,
        onJoined: (hostPeerId: String?) -> Unit,
        onError: (String) -> Unit
    ): PeerTransport?

    fun connectDirectLan(
        hostIp: String,
        port: Int,
        profile: PlayerProfile,
        onJoined: (hostPeerId: String?) -> Unit,
        onError: (String) -> Unit
    ): PeerTransport? = null

    fun hostUsbDirect(
        port: Int = UsbDirectTransport.DEFAULT_USB_TCP_PORT,
        profile: PlayerProfile,
        roomCode: String,
        onStatus: (String) -> Unit = {},
        onError: (String) -> Unit = {}
    ): Pair<PeerTransport, Int>? = null

    fun connectDirectUsb(
        hostIp: String,
        port: Int = UsbDirectTransport.DEFAULT_USB_TCP_PORT,
        profile: PlayerProfile,
        roomCode: String,
        onStatus: (String) -> Unit = {},
        onJoined: (hostPeerId: String?) -> Unit = {},
        onError: (String) -> Unit = {}
    ): PeerTransport? = null

    fun activeLanBoundPort(): Int = 0

    fun activeUsbBoundIp(): String? = null

    fun connectToDiscoveredLobby(
        lobby: DiscoveredLobby,
        profile: PlayerProfile,
        settings: NetworkSettings,
        onJoined: (hostPeerId: String?) -> Unit,
        onError: (String) -> Unit
    ): PeerTransport? = joinTransport(
        kind = lobby.channel,
        roomCode = lobby.roomCode.orEmpty(),
        profile = profile,
        settings = settings,
        onJoined = onJoined,
        onError = onError
    )

    fun stopActiveTransport()

    /** Stops [transport] only if it is still the factory's active transport. */
    fun stopTransportIfActive(transport: PeerTransport) {
        stopActiveTransport()
    }

    /**
     * Hosts one more live transport next to the ones already running, for a table where Players use
     * different connections. Returns null where a transport can't run alongside others.
     */
    fun hostAdditionalTransport(
        kind: TransportChannelKind,
        profile: PlayerProfile,
        settings: NetworkSettings,
        maxPeers: Int,
        presetId: String?,
        roomCode: String?,
        onRoomReady: (roomCode: String?) -> Unit,
        onError: (String) -> Unit
    ): PeerTransport? = null

    /** Stops just the [kind] transport, leaving the others running. */
    fun stopTransport(kind: TransportChannelKind) = Unit
}

/** Shown when an invite or saved choice needs Nearby on a device without Google Play services. */
internal const val NEARBY_UNAVAILABLE_NOTICE =
    "Nearby needs Google Play services, which this device doesn't have. Ask the host for a room code or a Wi-Fi invite."

/** Shown when an invite needs Bluetooth play on a device that can't do it. */
internal const val BLUETOOTH_UNAVAILABLE_NOTICE =
    "Bluetooth tables need Android 10 or newer and Bluetooth LE. Ask the host for a room code or a Wi-Fi invite."

/**
 * Android-backed [LiveTransportFactory] wiring [RemoteRelayTransport], [LanSocketTransport],
 * [NearbyConnectionsTransport], and [UsbDirectTransport] into [MultiplayerSessionCoordinator].
 */
class AndroidLiveTransportFactory(
    private val appContext: Context,
    private val permissionChecker: LocalDiscoveryPermissionChecker = AndroidPermissionChecker(appContext)
) : LiveTransportFactory {
    private val activeRelay = AtomicReference<RemoteRelayTransport?>(null)
    private val activeLan = AtomicReference<LanSocketTransport?>(null)
    private val activeNearby = AtomicReference<NearbyConnectionsTransport?>(null)
    private val activeUsb = AtomicReference<UsbDirectTransport?>(null)
    private val activeBluetooth = AtomicReference<BluetoothTransport?>(null)

    private fun stopBluetooth() {
        val transport = activeBluetooth.getAndSet(null) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) transport.stopAll()
    }

    /** True while [hostAdditionalTransport] runs, so hosting keeps the other transports alive. */
    @Volatile private var hostingAdditional = false

    override fun hostAdditionalTransport(
        kind: TransportChannelKind,
        profile: PlayerProfile,
        settings: NetworkSettings,
        maxPeers: Int,
        presetId: String?,
        roomCode: String?,
        onRoomReady: (roomCode: String?) -> Unit,
        onError: (String) -> Unit
    ): PeerTransport? {
        hostingAdditional = true
        return try {
            stopTransport(kind)
            hostTransport(
                kind = kind,
                profile = profile,
                settings = settings,
                starTopology = true,
                maxPeers = maxPeers,
                presetId = presetId,
                roomCode = roomCode,
                onRoomReady = onRoomReady,
                onError = onError
            )
        } finally {
            hostingAdditional = false
        }
    }

    override fun stopTransport(kind: TransportChannelKind) {
        when (kind) {
            TransportChannelKind.INTERNET_WEBRTC -> activeRelay.getAndSet(null)?.let { runCatching { it.closeAll() } }
            TransportChannelKind.LOCAL_LAN -> activeLan.getAndSet(null)?.let { runCatching { it.stopAll() } }
            TransportChannelKind.OFFLINE_NEARBY -> activeNearby.getAndSet(null)?.let { runCatching { it.stopAll() } }
            TransportChannelKind.USB_DIRECT -> activeUsb.getAndSet(null)?.let { runCatching { it.stop() } }
            TransportChannelKind.BLUETOOTH -> stopBluetooth()
            else -> Unit
        }
    }

    override fun activeLanBoundPort(): Int = activeLan.get()?.localBoundPort ?: 0

    override fun activeUsbBoundIp(): String? = activeUsb.get()?.boundIp

    override fun hostTransport(
        kind: TransportChannelKind,
        profile: PlayerProfile,
        settings: NetworkSettings,
        starTopology: Boolean,
        maxPeers: Int,
        isPublic: Boolean,
        presetId: String?,
        roomCode: String?,
        onRoomReady: (roomCode: String?) -> Unit,
        onError: (String) -> Unit
    ): PeerTransport? {
        if (!hostingAdditional) stopActiveTransport()
        val beaconLabel = LobbyBeaconCodec.encode(profile.displayName, presetId, maxPeers, roomCode)
        return runCatching {
            when (kind) {
                TransportChannelKind.INTERNET_WEBRTC -> {
                    val relay = RemoteRelayTransport(
                        localPeerId = profile.publicKeyHex,
                        settings = settings,
                        localPrivateKeyHex = profile.privateKeyHex
                    )
                    activeRelay.set(relay)
                    relay.createRoomViaSignaling(
                        starTopology = starTopology,
                        maxPeers = maxPeers,
                        isPublic = isPublic,
                        presetId = presetId,
                        hostName = profile.displayName,
                        onRoomCreated = { code -> onRoomReady(code) },
                        onError = onError
                    )
                    relay
                }
                TransportChannelKind.LOCAL_LAN -> {
                    if (!permissionChecker.hasWifiDiscoveryPermission()) {
                        onError("Nearby Wi-Fi permission is required to host on local Wi-Fi.")
                        return null
                    }
                    val lan = LanSocketTransport(appContext, profile.publicKeyHex, profile.displayName, profile.privateKeyHex)
                    activeLan.set(lan)
                    lan.startHosting(serviceLabel = beaconLabel, onStarted = { onRoomReady(null) }, onError = onError)
                    lan
                }
                TransportChannelKind.OFFLINE_NEARBY -> {
                    if (!permissionChecker.availableRadios().nearby) {
                        onError(NEARBY_UNAVAILABLE_NOTICE)
                        return null
                    }
                    if (!permissionChecker.hasNearbyPermission()) {
                        onError("Bluetooth & Nearby Devices permission is required to host Offline Nearby.")
                        return null
                    }
                    val nearby = NearbyConnectionsTransport(
                        context = appContext,
                        localPeerId = profile.publicKeyHex,
                        displayName = profile.displayName,
                        useStarStrategy = starTopology,
                        localPrivateKeyHex = profile.privateKeyHex
                    )
                    activeNearby.set(nearby)
                    nearby.startAdvertising(
                        endpointLabel = beaconLabel,
                        onStarted = { onRoomReady(null) },
                        onError = onError
                    )
                    nearby
                }
                TransportChannelKind.USB_DIRECT -> {
                    val usb = UsbDirectTransport(
                        context = appContext,
                        localPeerId = profile.publicKeyHex,
                        displayName = profile.displayName,
                        roomCode = roomCode?.takeIf { it.isNotBlank() } ?: "USBDIR"
                    )
                    activeUsb.set(usb)
                    // Lobby guests dial the default port, so never fall back to an unadvertised one here.
                    // Ready only once the other phone can reach this host (USB address bound or accessory open).
                    val bound = usb.startHost(
                        UsbDirectTransport.DEFAULT_USB_TCP_PORT,
                        onError = onError,
                        allowPortFallback = false,
                        onReady = { onRoomReady(null) }
                    )
                    if (bound <= 0) {
                        activeUsb.compareAndSet(usb, null)
                        return null
                    }
                    usb
                }
                TransportChannelKind.BLUETOOTH -> {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !permissionChecker.availableRadios().bluetooth) {
                        onError(BLUETOOTH_UNAVAILABLE_NOTICE)
                        return null
                    }
                    if (!permissionChecker.hasBluetoothPermission()) {
                        onError("Bluetooth permission is required to host over Bluetooth.")
                        return null
                    }
                    val bluetooth = BluetoothTransport(appContext, profile.publicKeyHex, profile.displayName, profile.privateKeyHex)
                    activeBluetooth.set(bluetooth)
                    bluetooth.startHosting(roomCode.orEmpty(), presetId, onStarted = { onRoomReady(null) }, onError = onError)
                    bluetooth
                }
                TransportChannelKind.LOCAL_WEB_HOST,
                TransportChannelKind.SMS_MMS_RCS,
                TransportChannelKind.ULTRASONIC_AUDIO -> {
                    onRoomReady(null)
                    null
                }
            }
        }.onFailure { err ->
            onError(err.message ?: "Unable to initialize ${kind.label}")
        }.getOrNull()
    }

    override fun joinTransport(
        kind: TransportChannelKind,
        roomCode: String,
        profile: PlayerProfile,
        settings: NetworkSettings,
        onJoined: (hostPeerId: String?) -> Unit,
        onError: (String) -> Unit
    ): PeerTransport? {
        stopActiveTransport()
        return runCatching {
            when (kind) {
                TransportChannelKind.INTERNET_WEBRTC -> {
                    val relay = RemoteRelayTransport(
                        localPeerId = profile.publicKeyHex,
                        settings = settings,
                        localPrivateKeyHex = profile.privateKeyHex
                    )
                    activeRelay.set(relay)
                    relay.joinRoomViaSignaling(
                        roomCode = roomCode,
                        onJoined = { _, hostId, _ -> onJoined(hostId.ifBlank { null }) },
                        onError = onError
                    )
                    relay
                }
                TransportChannelKind.LOCAL_LAN -> {
                    if (!permissionChecker.hasWifiDiscoveryPermission()) {
                        onError("Nearby Wi-Fi permission is required to scan local Wi-Fi.")
                        return null
                    }
                    val targetCode = roomCode.trim().uppercase().filter { it.isLetterOrDigit() }
                    if (targetCode.isBlank()) {
                        onError("A LAN room code or table selection is required to join.")
                        return null
                    }
                    val lan = LanSocketTransport(appContext, profile.publicKeyHex, profile.displayName, profile.privateKeyHex)
                    activeLan.set(lan)
                    val matched = AtomicBoolean(false)
                    lan.startDiscovery(
                        onLobbyFound = { lobby ->
                            val parsed = LobbyBeaconCodec.parse(lobby.serviceName) ?: return@startDiscovery
                            if (!parsed.roomCode.equals(targetCode, ignoreCase = true)) {
                                return@startDiscovery
                            }
                            val hostAddr = lobby.host.hostAddress ?: return@startDiscovery
                            if (!matched.compareAndSet(false, true)) return@startDiscovery
                            lan.stopDiscovery()
                            lan.connectToHost(
                                host = hostAddr,
                                port = lobby.port,
                                onConnected = { hostPeerId -> onJoined(hostPeerId) },
                                onError = onError
                            )
                        },
                        onError = onError
                    )
                    lan
                }
                TransportChannelKind.OFFLINE_NEARBY -> {
                    if (!permissionChecker.availableRadios().nearby) {
                        onError(NEARBY_UNAVAILABLE_NOTICE)
                        return null
                    }
                    if (!permissionChecker.hasNearbyPermission()) {
                        onError("Bluetooth & Nearby Devices permission is required to scan Nearby Offline.")
                        return null
                    }
                    val targetCode = roomCode.trim().uppercase().filter { it.isLetterOrDigit() }
                    if (targetCode.isBlank()) {
                        onError("A Nearby room code or table selection is required to join.")
                        return null
                    }
                    val nearby = NearbyConnectionsTransport(
                        context = appContext,
                        localPeerId = profile.publicKeyHex,
                        displayName = profile.displayName,
                        localPrivateKeyHex = profile.privateKeyHex
                    )
                    activeNearby.set(nearby)
                    val matched = AtomicBoolean(false)
                    nearby.startDiscovery(
                        onEndpointFound = { endpointId, name ->
                            val parsed = LobbyBeaconCodec.parse(name) ?: return@startDiscovery
                            if (!parsed.roomCode.equals(targetCode, ignoreCase = true)) {
                                return@startDiscovery
                            }
                            if (!matched.compareAndSet(false, true)) return@startDiscovery
                            nearby.stopDiscovery()
                            nearby.requestConnection(
                                endpointId = endpointId,
                                onConnected = { verifiedPeerId -> onJoined(verifiedPeerId) },
                                onError = onError
                            )
                        },
                        onError = onError
                    )
                    nearby
                }
                TransportChannelKind.USB_DIRECT -> {
                    val usb = UsbDirectTransport(appContext, profile.publicKeyHex, profile.displayName, roomCode = roomCode)
                    activeUsb.set(usb)
                    val hostIp = UsbDirectTransport.detectUsbInterfaceIp() ?: "127.0.0.1"
                    usb.connectToHost(hostIp, UsbDirectTransport.DEFAULT_USB_TCP_PORT, onConnected = onJoined, onError = onError)
                    usb
                }
                TransportChannelKind.BLUETOOTH -> {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !permissionChecker.availableRadios().bluetooth) {
                        onError(BLUETOOTH_UNAVAILABLE_NOTICE)
                        return null
                    }
                    if (!permissionChecker.hasBluetoothPermission()) {
                        onError("Bluetooth permission is required to join over Bluetooth.")
                        return null
                    }
                    val bluetooth = BluetoothTransport(appContext, profile.publicKeyHex, profile.displayName, profile.privateKeyHex)
                    activeBluetooth.set(bluetooth)
                    bluetooth.join(roomCode, onConnected = { hostPeerId -> onJoined(hostPeerId) }, onError = onError)
                    bluetooth
                }
                TransportChannelKind.LOCAL_WEB_HOST,
                TransportChannelKind.SMS_MMS_RCS,
                TransportChannelKind.ULTRASONIC_AUDIO -> null
            }
        }.onFailure { err ->
            onError(err.message ?: "Unable to join via ${kind.label}")
        }.getOrNull()
    }

    override fun connectDirectLan(
        hostIp: String,
        port: Int,
        profile: PlayerProfile,
        onJoined: (hostPeerId: String?) -> Unit,
        onError: (String) -> Unit
    ): PeerTransport? {
        stopActiveTransport()
        return runCatching {
            val lan = LanSocketTransport(appContext, profile.publicKeyHex, profile.displayName, profile.privateKeyHex)
            activeLan.set(lan)
            lan.connectToHost(
                host = hostIp.trim(),
                port = port,
                onConnected = { hostPeerId -> onJoined(hostPeerId) },
                onError = onError
            )
            lan
        }.onFailure { err ->
            onError(err.message ?: "Unable to connect to LAN host $hostIp:$port")
        }.getOrNull()
    }

    override fun hostUsbDirect(
        port: Int,
        profile: PlayerProfile,
        roomCode: String,
        onStatus: (String) -> Unit,
        onError: (String) -> Unit
    ): Pair<PeerTransport, Int>? {
        stopActiveTransport()
        return runCatching {
            val usb = UsbDirectTransport(
                context = appContext,
                localPeerId = profile.publicKeyHex,
                displayName = profile.displayName,
                roomCode = roomCode,
                onStatusUpdate = onStatus
            )
            activeUsb.set(usb)
            val bound = usb.startHost(port, onError = onError)
            if (bound <= 0) {
                activeUsb.compareAndSet(usb, null)
                return null
            }
            usb to bound
        }.onFailure { err ->
            onError(err.message ?: "Unable to start USB Direct host")
        }.getOrNull()
    }

    override fun connectDirectUsb(
        hostIp: String,
        port: Int,
        profile: PlayerProfile,
        roomCode: String,
        onStatus: (String) -> Unit,
        onJoined: (hostPeerId: String?) -> Unit,
        onError: (String) -> Unit
    ): PeerTransport? {
        stopActiveTransport()
        return runCatching {
            val usb = UsbDirectTransport(
                context = appContext,
                localPeerId = profile.publicKeyHex,
                displayName = profile.displayName,
                roomCode = roomCode,
                onStatusUpdate = onStatus
            )
            activeUsb.set(usb)
            usb.connectToHost(hostIp.trim(), port, onConnected = onJoined, onError = onError)
            usb
        }.onFailure { err ->
            onError(err.message ?: "Unable to connect via USB Direct")
        }.getOrNull()
    }

    override fun connectToDiscoveredLobby(
        lobby: DiscoveredLobby,
        profile: PlayerProfile,
        settings: NetworkSettings,
        onJoined: (hostPeerId: String?) -> Unit,
        onError: (String) -> Unit
    ): PeerTransport? {
        stopActiveTransport()
        return runCatching {
            when (lobby.channel) {
                TransportChannelKind.INTERNET_WEBRTC -> {
                    val code = lobby.roomCode ?: return null
                    joinTransport(TransportChannelKind.INTERNET_WEBRTC, code, profile, settings, onJoined, onError)
                }
                TransportChannelKind.LOCAL_LAN -> {
                    val host = lobby.lanHost ?: return null
                    val port = lobby.lanPort ?: return null
                    val lan = LanSocketTransport(appContext, profile.publicKeyHex, profile.displayName, profile.privateKeyHex)
                    activeLan.set(lan)
                    lan.connectToHost(
                        host = host,
                        port = port,
                        onConnected = { hostPeerId -> onJoined(hostPeerId) },
                        onError = onError
                    )
                    lan
                }
                TransportChannelKind.OFFLINE_NEARBY -> {
                    if (!permissionChecker.availableRadios().nearby) {
                        onError(NEARBY_UNAVAILABLE_NOTICE)
                        return null
                    }
                    if (!permissionChecker.hasNearbyPermission()) {
                        onError("Bluetooth & Nearby Devices permission is required to join Nearby Offline.")
                        return null
                    }
                    val endpointId = lobby.nearbyEndpointId ?: return null
                    val nearby = NearbyConnectionsTransport(
                        context = appContext,
                        localPeerId = profile.publicKeyHex,
                        displayName = profile.displayName,
                        localPrivateKeyHex = profile.privateKeyHex
                    )
                    activeNearby.set(nearby)
                    nearby.requestConnection(
                        endpointId = endpointId,
                        onConnected = { verifiedPeerId -> onJoined(verifiedPeerId) },
                        onError = onError
                    )
                    nearby
                }
                TransportChannelKind.USB_DIRECT -> {
                    val host = lobby.lanHost ?: UsbDirectTransport.detectUsbInterfaceIp() ?: "127.0.0.1"
                    val port = lobby.lanPort ?: UsbDirectTransport.DEFAULT_USB_TCP_PORT
                    connectDirectUsb(host, port, profile, lobby.roomCode ?: "USBDIR", onJoined = onJoined, onError = onError)
                }
                // Found again by its code: a host's Bluetooth address can change between scan and tap.
                TransportChannelKind.BLUETOOTH ->
                    joinTransport(lobby.channel, lobby.roomCode.orEmpty(), profile, settings, onJoined, onError)
                TransportChannelKind.LOCAL_WEB_HOST,
                TransportChannelKind.SMS_MMS_RCS,
                TransportChannelKind.ULTRASONIC_AUDIO -> null
            }
        }.onFailure { err ->
            onError(err.message ?: "Unable to connect to ${lobby.hostName}")
        }.getOrNull()
    }

    override fun stopActiveTransport() {
        activeRelay.getAndSet(null)?.let { runCatching { it.closeAll() } }
        activeLan.getAndSet(null)?.let { runCatching { it.stopAll() } }
        activeNearby.getAndSet(null)?.let { runCatching { it.stopAll() } }
        activeUsb.getAndSet(null)?.let { runCatching { it.stop() } }
        stopBluetooth()
    }

    override fun stopTransportIfActive(transport: PeerTransport) {
        when (transport) {
            is RemoteRelayTransport -> if (activeRelay.compareAndSet(transport, null)) runCatching { transport.closeAll() }
            is LanSocketTransport -> if (activeLan.compareAndSet(transport, null)) runCatching { transport.stopAll() }
            is NearbyConnectionsTransport -> if (activeNearby.compareAndSet(transport, null)) runCatching { transport.stopAll() }
            is UsbDirectTransport -> if (activeUsb.compareAndSet(transport, null)) runCatching { transport.stop() }
            is BluetoothTransport -> if (activeBluetooth.get() === transport) stopBluetooth()
        }
    }
}

/**
 * Lifecycle-aware state holder surviving configuration changes (Issue #14), coordinating
 * local persistence, navigation, active [TableMatchController], live P2P [MultiplayerSessionCoordinator]
 * (Issue #15), multi-connection [LobbyDiscoveryCoordinator], and `mcg://join?...` deep-link / QR invite handling (Issue #16).
 */
class AppViewModel(
    private val repository: AppPersistenceGateway,
    val registry: FamilyRegistry = DefaultFamilyRegistry.create(),
    private val transportFactory: LiveTransportFactory? = null,
    private val discoveryCoordinator: LobbyDiscoveryCoordinator? = null,
    private val permissionChecker: LocalDiscoveryPermissionChecker? = null,
    private val appContext: Context? = null,
    private val offlineWebBuildStore: OfflineWebBuildStore? = appContext?.let { OfflineWebBuildStore(it.filesDir) }
) : ViewModel() {

    private val initialProfile = repository.loadOrCreateProfile()
    private val seedRng = SecureRandom()
    private val webStateVersion = AtomicLong(1L)
    private val browserHostSessionGen = AtomicLong(0L)
    private val pendingJoinGen = AtomicLong(0L)
    private val roomOwnershipLock = Any()
    /** True while a live host attempt has published provisional host state before onRoomReady commits it. */
    private var provisionalHostInFlight: Boolean = false
    private var lastCommittedIsHost: Boolean = false
    private var lastCommittedHostPeerId: String = ""

    /** The join attempt the latest call started; a dialog waits for [AppUiState.joinOutcome] of this one. */
    fun latestJoinAttempt(): Long = pendingJoinGen.get()

    /** Advances host-attempt ownership under [roomOwnershipLock] so stale startup callbacks become no-ops. */
    private fun invalidatePendingHostAttempt(clearProvisionalHost: Boolean = true): Long = synchronized(roomOwnershipLock) {
        if (clearProvisionalHost) provisionalHostInFlight = false
        hostP2pAttemptGen.incrementAndGet()
    }

    /**
     * Stops waiting on the join in progress: its callbacks no longer report, so report its end here,
     * or a dialog waiting on that attempt would show "Connecting" forever.
     */
    private fun cancelPendingJoin(clearProvisionalHost: Boolean = true) {
        invalidatePendingHostAttempt(clearProvisionalHost = clearProvisionalHost)
        val superseded = pendingJoinGen.getAndIncrement()
        _uiState.update { it.copy(joinOutcome = JoinOutcome(superseded, null, cancelled = true), joiningAttempt = null) }
    }

    private fun reportJoinOutcome(attempt: Long, error: String?) {
        _uiState.update {
            val ended = it.copy(joinOutcome = JoinOutcome(attempt, error))
            when {
                // A newer attempt (an invite opened meanwhile) replaced the one the form waits on, so its end counts too.
                it.joiningAttempt == null || attempt < it.joiningAttempt -> ended
                error == null -> ended.withJoinFormClosed()
                else -> ended.copy(joiningAttempt = null, joinError = error)
            }
        }
    }

    private fun AppUiState.withJoinFormClosed(): AppUiState =
        copy(showJoinDialog = false, joinInput = "", joinError = null, joinAsSpectator = false, joiningAttempt = null)

    /**
     * Closes the join form if what it submitted is done (a turn code, or a join that already connected),
     * or else keeps it open to wait for the join that started after [attemptBefore].
     */
    private fun settleJoinForm(attemptBefore: Long) {
        val attempt = latestJoinAttempt()
        _uiState.update {
            val outcome = it.joinOutcome?.takeIf { ended -> ended.attempt == attempt }
            when {
                attempt == attemptBefore || (outcome != null && outcome.error == null) -> it.withJoinFormClosed()
                outcome != null -> it.copy(joiningAttempt = null, joinError = outcome.error)
                else -> it.copy(joiningAttempt = attempt, joinError = null)
            }
        }
    }
    private val browserTokenToSeat = ConcurrentHashMap<String, Pair<Int, String>>()
    private var localWebHostServer: LocalWebHostServer? = null
    private var activeLobbySeatCount: Int = 4
    private val hostP2pAttemptGen = AtomicLong(0L)

    val sessionCoordinator: MultiplayerSessionCoordinator = MultiplayerSessionCoordinator(
        profile = initialProfile,
        registry = registry
    )

    private val _uiState = MutableStateFlow(
        AppUiState(
            profile = initialProfile,
            favorites = repository.loadFavorites(),
            customGameNames = repository.loadCustomGameNames(),
            savedRulesets = repository.loadSavedRulesets(),
            pausedMatches = repository.loadPausedMatches(),
            dealHistory = repository.loadDealHistory(),
            stats = repository.loadStats(),
            uiPrefs = repository.loadUiPreferences(),
            networkSettings = repository.loadNetworkSettings(),
            offlineWebBuild = OfflineWebBuildStatus.from(offlineWebBuildStore?.keptManifest()),
            radios = permissionChecker?.availableRadios() ?: LocalRadios()
        )
    )
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    /**
     * Mirrors the coordinator's room state (membership, readiness, votes) into [uiState] for the ViewModel's
     * lifetime. Unconfined so it needs no Main dispatcher; [MutableStateFlow.update] is thread-safe.
     */
    private val roomStateMirrorScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    init {
        roomStateMirrorScope.launch {
            sessionCoordinator.roomState.collect { room ->
                _uiState.update {
                    if (it.roomState == room) it
                    else it.copy(
                        roomState = room,
                        // "Fits Lobby" means nothing without a room: drop it so the filter count stays true.
                        browseFilter = if (!room.isActive && it.browseFilter.fitLobbyOnly) it.browseFilter.copy(fitLobbyOnly = false) else it.browseFilter
                    )
                }
            }
        }
        roomStateMirrorScope.launch {
            sessionCoordinator.safetyCodes.collect { codes -> _uiState.update { it.copy(safetyCodes = codes) } }
        }
        sessionCoordinator.onLobbySynced = { sync -> handleIncomingLobbySync(sync) }
        sessionCoordinator.acceptRemoteSeatMove = { matchId, seatIndex, encoded, sequence ->
            handleRemoteSeatMove(matchId, seatIndex, encoded, sequence)
        }
        sessionCoordinator.onRulesPreviewReceived = { preview -> handleIncomingRulesPreview(preview) }
        sessionCoordinator.onResyncRequested = { fromPeerId, req -> handleIncomingResyncRequest(fromPeerId, req) }
        sessionCoordinator.onSeatViewReceived = { view -> handleIncomingSeatView(view) }
        sessionCoordinator.onBotTakeoverReceived = { takeover -> handleIncomingBotTakeover(takeover) }
        sessionCoordinator.onSeatRefused = { leaveTableWithoutASeat() }
        sessionCoordinator.ownSeatShownWithAi = { ownSeatIsWithAi() }
        sessionCoordinator.onCalloutReceived = { said -> handleIncomingCallout(said) }
        sessionCoordinator.onRuleProposalApproved = { matchId, key, value -> handleApprovedHouseRuleProposal(matchId, key, value) }
        sessionCoordinator.onAutoResyncNeeded = { syncRoomState() }
        sessionCoordinator.onHostMigrated = { _, _ ->
            syncRoomState()
            // The new Hub of a Match in progress: everyone at the table waits for its first Seat View.
            publishSeatViews(resendAll = true)
        }
        sessionCoordinator.onPeerGreeted = { peerId, name -> if (!handlePeerGreetedOnMixedTable(peerId, name)) showTableToArrival(peerId) }
    }

    private val discoveryListener = object : LobbyDiscoveryListener {
        override fun onLobbyDiscovered(lobby: DiscoveredLobby) {
            _uiState.update { st ->
                val merged = (st.discoveredLobbies.filterNot { it.id == lobby.id } + lobby)
                    .sortedByDescending { it.discoveredAtMs }
                st.copy(discoveredLobbies = merged)
            }
        }

        override fun onLobbyLost(lobbyId: String) {
            _uiState.update { st ->
                st.copy(discoveredLobbies = st.discoveredLobbies.filterNot { it.id == lobbyId })
            }
        }

        override fun onInternetRoomsReplaced(rooms: List<DiscoveredLobby>) {
            _uiState.update { st ->
                val nonInternet = st.discoveredLobbies.filterNot { it.channel == TransportChannelKind.INTERNET_WEBRTC }
                val merged = (nonInternet + rooms).sortedByDescending { it.discoveredAtMs }
                st.copy(discoveredLobbies = merged)
            }
        }

        override fun onChannelStatus(channel: TransportChannelKind, status: String) {
            _uiState.update { st ->
                st.copy(lobbyChannelStatuses = st.lobbyChannelStatuses + (channel to status))
            }
        }
    }

    fun showPermissionNotice(message: String) {
        _uiState.update { it.copy(permissionNotice = message) }
    }

    fun clearPermissionNotice() {
        _uiState.update { it.copy(permissionNotice = null) }
    }

    fun clearStorageNotice() {
        val dismissed = _uiState.value.storageNotice
        _uiState.update { it.copy(storageNotice = null) }
        // The player has now read where the old replays went, so stop reporting it.
        // Acknowledge exactly the paths named in the notice that was on screen, never a newer one.
        val shown = replayRecoveryNotice
        if (dismissed != null && shown != null && dismissed == shown.first) {
            replayRecoveryNotice = null
            runCatching { repository.acknowledgeReplayRecovery(shown.second) }
        }
    }

    /** The replay-recovery notice text and the paths it names, acknowledged once it's dismissed. */
    @Volatile private var replayRecoveryNotice: Pair<String, List<String>>? = null

    private fun reportStorageFailure(action: String, error: Throwable) {
        val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
        _uiState.update { it.copy(storageNotice = "$action: $detail") }
    }

    fun navigateHome(tab: HomeTab? = null) {
        val nextTab = tab ?: _uiState.value.activeTab
        _uiState.update {
            it.copy(
                screen = AppScreen.Home,
                activeTab = nextTab,
                selectedCardIds = emptySet(),
                callouts = TableCallouts()
            )
        }
        if (nextTab == HomeTab.LOBBIES) onLobbiesTabEntered() else stopLobbyDiscovery()
    }

    fun selectTab(tab: HomeTab) {
        _uiState.update { it.copy(screen = AppScreen.Home, activeTab = tab) }
        if (tab == HomeTab.LOBBIES) onLobbiesTabEntered() else stopLobbyDiscovery()
    }

    private fun hasAnyLocalScanPermission(): Boolean {
        val checker = permissionChecker ?: return true
        return listOf(TransportChannelKind.LOCAL_LAN, TransportChannelKind.OFFLINE_NEARBY, TransportChannelKind.BLUETOOTH)
            .any(checker::canScanOver)
    }

    /** Checks again which radios can be used: Google Play services can be turned on or off while the app is open. */
    fun refreshAvailableRadios() {
        val radios = permissionChecker?.availableRadios() ?: LocalRadios()
        _uiState.update { st ->
            if (st.radios == radios) return@update st
            // A hidden choice must not stay selected.
            st.copy(
                radios = radios,
                lobbyChannelFilter = st.lobbyChannelFilter?.takeIf(radios::supports),
                joinTransportKind = st.joinTransportKind.takeIf(radios::supports) ?: TransportChannelKind.INTERNET_WEBRTC
            )
        }
    }

    private fun onLobbiesTabEntered() {
        val state = _uiState.value
        val autoLocal = state.networkSettings.autoScanWifiAndBluetooth
        val autoOnline = state.networkSettings.autoRefreshOnlineRooms
        if (autoLocal && hasAnyLocalScanPermission()) {
            startLobbyDiscovery()
            if (!autoOnline) {
                _uiState.update { st ->
                    st.copy(
                        lobbyChannelStatuses = st.lobbyChannelStatuses + (TransportChannelKind.INTERNET_WEBRTC to "Auto-refresh off • Tap Refresh")
                    )
                }
            }
            return
        }

        discoveryCoordinator?.stopDiscovery()
        val localLabel = if (autoLocal) "Permission required" else "Auto-scan off • Tap Scan"
        val onlineLabel = if (autoOnline) "Refreshing…" else "Auto-refresh off • Tap Refresh"
        _uiState.update { st ->
            st.copy(
                isScanningLobbies = false,
                lobbyChannelStatuses = st.lobbyChannelStatuses + mapOf(
                    TransportChannelKind.LOCAL_LAN to localLabel,
                    TransportChannelKind.OFFLINE_NEARBY to localLabel,
                    TransportChannelKind.BLUETOOTH to localLabel,
                    TransportChannelKind.INTERNET_WEBRTC to onlineLabel
                )
            )
        }
        if (autoOnline) {
            discoveryCoordinator?.refreshInternetRooms(state.networkSettings, discoveryListener)
        }
    }

    fun startLobbyDiscovery() {
        val state = _uiState.value
        if (!hasAnyLocalScanPermission()) {
            refreshInternetRoomsOnly("Wi-Fi & Bluetooth discovery permissions are required to scan for nearby tables.")
            return
        }
        _uiState.update { it.copy(isScanningLobbies = true, permissionNotice = null) }
        discoveryCoordinator?.startDiscovery(state.profile, state.networkSettings, discoveryListener)
    }

    /** Starts scanning; [partialPermissionNotice] keeps a note that only some channels were allowed. */
    fun refreshLobbyDiscovery(partialPermissionNotice: String? = null) {
        val state = _uiState.value
        if (!hasAnyLocalScanPermission()) {
            refreshInternetRoomsOnly("Wi-Fi & Bluetooth discovery permissions are required to scan for nearby tables.")
            return
        }
        _uiState.update { it.copy(isScanningLobbies = true, permissionNotice = partialPermissionNotice) }
        discoveryCoordinator?.startDiscovery(
            profile = state.profile,
            settings = state.networkSettings,
            listener = discoveryListener,
            forceRefreshOnlineRooms = true
        )
    }

    fun refreshInternetRoomsOnly(permissionDeniedMessage: String? = null) {
        val state = _uiState.value
        discoveryCoordinator?.stopDiscovery()
        _uiState.update { st ->
            st.copy(
                isScanningLobbies = false,
                permissionNotice = permissionDeniedMessage ?: st.permissionNotice,
                lobbyChannelStatuses = st.lobbyChannelStatuses + mapOf(
                    TransportChannelKind.LOCAL_LAN to "Permission required",
                    TransportChannelKind.OFFLINE_NEARBY to "Permission required",
                    TransportChannelKind.BLUETOOTH to "Permission required"
                )
            )
        }
        discoveryCoordinator?.refreshInternetRooms(state.networkSettings, discoveryListener)
    }

    fun stopLobbyDiscovery() {
        discoveryCoordinator?.stopDiscovery()
        _uiState.update { st ->
            val updatedStatuses = if (!st.networkSettings.autoScanWifiAndBluetooth) {
                st.lobbyChannelStatuses + mapOf(
                    TransportChannelKind.LOCAL_LAN to "Auto-scan off • Tap Scan",
                    TransportChannelKind.OFFLINE_NEARBY to "Auto-scan off • Tap Scan",
                    TransportChannelKind.BLUETOOTH to "Auto-scan off • Tap Scan"
                )
            } else {
                st.lobbyChannelStatuses
            }
            st.copy(isScanningLobbies = false, lobbyChannelStatuses = updatedStatuses)
        }
    }

    fun setLobbyChannelFilter(channel: TransportChannelKind?) {
        _uiState.update { it.copy(lobbyChannelFilter = channel) }
    }

    fun joinDiscoveredLobby(lobby: DiscoveredLobby, asSpectator: Boolean = false) {
        if (lobby.channel == TransportChannelKind.LOCAL_LAN || lobby.channel == TransportChannelKind.USB_DIRECT) {
            val host = lobby.lanHost?.trim().orEmpty()
            val port = lobby.lanPort ?: -1
            if (host.isNotEmpty() && !LocalWebHostServer.isAllowedLocalHostHeader(host)) {
                _uiState.update { it.copy(pendingInviteNotice = "Rejected non-local LAN/USB lobby host") }
                return
            }
            if (port != -1 && port !in 1..65535) {
                _uiState.update { it.copy(pendingInviteNotice = "Rejected invalid LAN/USB lobby port") }
                return
            }
        }
        stopLobbyDiscovery()
        sessionCoordinator.clearError()
        _uiState.update { it.copy(roomState = sessionCoordinator.roomState.value) }
        val state = _uiState.value
        val preset = lobby.presetId?.let { registry.getPreset(it) }
            ?: registry.getPreset("spades")
            ?: registry.allPresets().first()
        val roomLabel = lobby.roomCode ?: lobby.hostName.take(6).uppercase().ifBlank { "LOCAL" }
        val playMode = playModeFor(lobby.channel)
        val loc = state.effectiveLocale.code
        val localizedPresetName = CatalogLocalizationRegistry.resolvePreset(preset.id, loc)?.displayName ?: preset.displayName
        invalidatePendingHostAttempt()
        val gen = pendingJoinGen.incrementAndGet()

        // First commit wins: the transport callback and the caller can both see the other's flag.
        val joinCommitted = AtomicBoolean(false)

        fun commitDiscoveredJoin(hostPeerId: String?) {
            if (pendingJoinGen.get() != gen || !joinCommitted.compareAndSet(false, true)) return
            reportJoinOutcome(gen, null)
            joinedAddress = if (lobby.roomCode == null && lobby.lanHost != null && lobby.lanPort != null) lobby.channel to "${lobby.lanHost}:${lobby.lanPort}" else null
            sessionCoordinator.joinRoom(
                roomCode = roomLabel,
                hostPeerId = hostPeerId,
                transportKind = lobby.channel,
                asSpectator = asSpectator,
                sendHello = true,
                hostName = lobby.hostName
            )
            keepReplacedTable()
            _uiState.update {
                it.copy(
                    screen = AppScreen.Lobby(preset = preset, ruleset = preset.defaultRuleset, initialPlayMode = playMode),
                    roomState = sessionCoordinator.roomState.value,
                    pendingInviteNotice = GameplayLocalization.ui("connectedToNoticeFormat", loc, lobby.hostName, localizedPresetName)
                )
            }
        }

        if (transportFactory == null) {
            commitDiscoveredJoin(null)
            return
        }

        val transportAttached = AtomicBoolean(false)
        val joinedFired = AtomicBoolean(false)
        val joinedHostPeer = AtomicReference<String?>(null)
        val syncError = AtomicReference<String?>(null)
        val liveTransport = transportFactory.connectToDiscoveredLobby(
            lobby = lobby,
            profile = state.profile,
            settings = state.networkSettings,
            onJoined = { hostPeerId ->
                if (pendingJoinGen.get() != gen) return@connectToDiscoveredLobby
                joinedHostPeer.set(hostPeerId)
                joinedFired.set(true)
                if (transportAttached.get()) {
                    commitDiscoveredJoin(hostPeerId)
                }
            },
            onError = { err ->
                if (pendingJoinGen.get() != gen) return@connectToDiscoveredLobby
                syncError.compareAndSet(null, err)
                reportJoinOutcome(gen, err)
                sessionCoordinator.reportError("${lobby.hostName}: $err")
                _uiState.update {
                    it.copy(
                        roomState = sessionCoordinator.roomState.value,
                        pendingInviteNotice = "${lobby.hostName}: $err"
                    )
                }
            }
        )
        if (liveTransport == null || syncError.get() != null) {
            transportFactory.stopActiveTransport()
            val errMsg = syncError.get() ?: "Unable to connect to ${lobby.hostName}"
            sessionCoordinator.reportError("${lobby.hostName}: $errMsg")
            _uiState.update {
                it.copy(
                    roomState = sessionCoordinator.roomState.value,
                    pendingInviteNotice = "${lobby.hostName}: $errMsg"
                )
            }
            return
        }
        sessionCoordinator.attachTransport(liveTransport, lobby.channel)
        transportAttached.set(true)
        if (joinedFired.get()) {
            commitDiscoveredJoin(joinedHostPeer.get())
        } else {
            _uiState.update {
                it.copy(
                    roomState = sessionCoordinator.roomState.value,
                    pendingInviteNotice = "Connecting to ${lobby.hostName}…"
                )
            }
        }
    }

    fun openBrowseWithFamily(familyId: String?) {
        stopLobbyDiscovery()
        _uiState.update {
            it.copy(
                screen = AppScreen.Home,
                activeTab = HomeTab.BROWSE,
                browseFilter = it.browseFilter.copy(
                    selectedFamilyId = familyId,
                    fitLobbyOnly = false
                )
            )
        }
    }

    fun openBrowseForLobby() {
        stopLobbyDiscovery()
        _uiState.update {
            it.copy(
                screen = AppScreen.Home,
                activeTab = HomeTab.BROWSE,
                browseFilter = it.browseFilter.copy(
                    fitLobbyOnly = true,
                    selectedPlayerCount = null
                )
            )
        }
    }

    fun updateBrowseFilter(transform: (BrowseFilterState) -> BrowseFilterState) {
        _uiState.update { it.copy(browseFilter = transform(it.browseFilter)) }
    }

    fun clearBrowseFilters() {
        _uiState.update {
            it.copy(browseFilter = it.browseFilter.cleared())
        }
    }

    fun openProfileAndSettings() {
        stopLobbyDiscovery()
        _uiState.update { it.copy(screen = AppScreen.Home, activeTab = HomeTab.PROFILE) }
    }

    fun openTutorial(preset: PresetMetadata, ruleset: Ruleset) {
        _uiState.update { it.copy(screen = AppScreen.Tutorial(preset, ruleset)) }
    }

    fun openLobby(preset: PresetMetadata, ruleset: Ruleset, initialPlayMode: PlayMode? = null, initialSeatCount: Int? = null) {
        activeLobbySeatCount = (initialSeatCount ?: preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers)
            .coerceIn(2, preset.maxPlayers.coerceAtLeast(2))
        _uiState.update { it.copy(screen = AppScreen.Lobby(preset, ruleset, initialPlayMode, initialSeatCount)) }
        notifyWebStateChanged()
    }

    /** Goes back to the lobby of the room that is still open, with the game and rules its Host last chose. */
    fun returnToRoom() {
        val room = sessionCoordinator.roomState.value
        if (!room.isActive) return
        val preset = room.previewPresetId?.let { registry.getPreset(it) }
            ?: registry.getPreset("spades")
            ?: registry.allPresets().first()
        val ruleset = room.syncedRulesetCode
            ?.let { code -> runCatching { RulesetCodec.fromShareCode(code) }.getOrNull() }
            ?.takeIf { it.presetId == preset.id }
            ?: preset.defaultRuleset
        stopLobbyDiscovery()
        openLobby(preset, ruleset, room.transportKind.playMode, room.previewSeatCount)
    }

    /** Joins the table this device last left again, with the same room code. */
    fun rejoinLeftTable(): Boolean {
        val left = _uiState.value.leftTable ?: return false
        return joinRoomByPayload(
            payload = InviteLinkPayload(roomCode = left.roomCode, presetId = left.presetId),
            transportKind = TransportChannelKind.INTERNET_WEBRTC,
            asSpectator = left.asSpectator
        )
    }

    fun dismissLeftTable() {
        _uiState.update { it.copy(leftTable = null) }
    }

    /** Keeps the configured lobby seat count synced with Browser Host seat admission. */
    fun setActiveLobbySeatCount(seatCount: Int) {
        activeLobbySeatCount = seatCount.coerceAtLeast(2)
        notifyWebStateChanged()
    }

    fun openGameBuilder() {
        _uiState.update { it.copy(screen = AppScreen.GameBuilder) }
    }

    fun openGameEditor(game: Ruleset) {
        _uiState.update { it.copy(screen = AppScreen.GameEditor(game)) }
    }

    fun openGlossary() {
        _uiState.update { it.copy(screen = AppScreen.GlossaryIndex) }
    }

    fun openGlossaryEntry(entryId: String) {
        _uiState.update { it.copy(screen = AppScreen.GlossaryDetail(entryId)) }
    }

    fun toggleFavorite(presetId: String) {
        val updated = _uiState.value.favorites.let { if (presetId in it) it - presetId else it + presetId }
        repository.saveFavorites(updated)
        _uiState.update { it.copy(favorites = updated) }
    }

    fun setCustomGameName(presetId: String, customName: String?) {
        val clean = customName?.trim()?.take(48).orEmpty()
        val updated = if (clean.isEmpty()) {
            _uiState.value.customGameNames - presetId
        } else {
            _uiState.value.customGameNames + (presetId to clean)
        }
        repository.saveCustomGameNames(updated)
        _uiState.update { it.copy(customGameNames = updated) }
    }

    fun saveCustomRuleset(custom: Ruleset): Boolean {
        val existing = _uiState.value.savedRulesets
        if (existing.none { it.id == custom.id } && existing.size >= MAX_SAVED_RULESETS) {
            _uiState.update {
                it.copy(storageNotice = "Could not save ruleset: you already have $MAX_SAVED_RULESETS saved rulesets. Delete one and try again.")
            }
            return false
        }
        val updated = existing.filterNot { it.id == custom.id } + custom
        val saved = runCatching { repository.saveRulesets(updated) }
        saved.exceptionOrNull()?.let { err ->
            reportStorageFailure("Could not save ruleset", err)
            return false
        }
        _uiState.update { it.copy(savedRulesets = updated) }
        return true
    }

    fun deleteCustomRuleset(id: String): Boolean {
        val updated = _uiState.value.savedRulesets.filterNot { it.id == id }
        runCatching { repository.saveRulesets(updated) }.exceptionOrNull()?.let { err ->
            reportStorageFailure("Could not delete ruleset", err)
            return false
        }
        _uiState.update { it.copy(savedRulesets = updated) }
        return true
    }

    fun updateProfileName(newName: String) {
        val clean = BotIdentityCatalog.sanitizeHumanName(newName, fallback = "Player")
        val updated = _uiState.value.profile.copy(displayName = clean)
        runCatching { repository.saveProfile(updated) }.exceptionOrNull()?.let { err ->
            reportStorageFailure("Could not save your name", err)
            if (err !is com.cardgames.app.data.ProfileMetadataWriteException) return
        }
        sessionCoordinator.updateProfile(updated, resetSession = false)
        _uiState.update { it.copy(profile = updated, roomState = sessionCoordinator.roomState.value) }
    }

    /**
     * Rotates the local Ed25519 identity keypair while keeping the player's display name and avatar color,
     * preventing long-term cross-session peer correlation.
     */
    fun rotateIdentityKey(): Boolean {
        val current = _uiState.value.profile
        // One rotation at a time: a second one while the last one's paused-match rebind is unfinished
        // would replace the only record that can still repair those snapshots.
        if (runCatching { repository.hasUnfinishedRebind(current.publicKeyHex) }.getOrDefault(true)) {
            reportStorageFailure(
                "Your last key change is still being applied to paused matches",
                java.io.IOException("try again later")
            )
            return false
        }
        val rotated = com.cardgames.core.crypto.Ed25519.createProfile(current.displayName)
            .copy(avatarColorHex = current.avatarColorHex)
        // The repository records the old-to-new mapping before committing the new key, so the paused-match
        // rebind is retried on a later launch if it cannot finish now.
        val saved = runCatching { repository.rotateIdentity(current.publicKeyHex, rotated) }
        saved.exceptionOrNull()?.let { err ->
            if (err is com.cardgames.app.data.ProfileMetadataWriteException) {
                // The new key is the saved identity now: use it, and say only the profile file lagged.
                reportStorageFailure("Your new identity key is saved, but your profile file couldn't be updated", err)
            } else {
                reportStorageFailure("Could not rotate your identity key", err)
                return false
            }
        }
        invalidatePendingHostAttempt()
        transportFactory?.stopActiveTransport()
        sessionCoordinator.updateProfile(rotated, resetSession = true)
        _uiState.update {
            it.copy(
                profile = rotated,
                pausedMatches = repository.loadPausedMatches(),
                roomState = sessionCoordinator.roomState.value
            )
        }
        return true
    }

    /**
     * Permanently erases all locally stored stats, replays, custom rulesets, preferences, and secrets,
     * generating a fresh local identity keypair and clearing all in-memory session & turn artifacts.
     */
    fun eraseAllLocalData(context: Context? = null): Boolean {
        cancelPendingJoin()
        stopLobbyDiscovery()
        transportFactory?.stopActiveTransport()
        stopLocalWebHost(context)
        NfcHcePayloadStore.clear()
        (context ?: appContext)?.let { ctx -> runCatching { java.io.File(ctx.cacheDir, "turns").deleteRecursively() } }
        // The kept website is only a cache: failing to delete it must not keep the identity and
        // private records. Try both, then say what's left to retry.
        val webCopyErased = eraseOfflineWebBuild()
        val freshProfile = runCatching { repository.eraseAllLocalData() }.getOrElse { err ->
            val alsoWeb = if (webCopyErased) "" else " or the kept web version"
            reportStorageFailure("Could not erase your profile and records$alsoWeb", err)
            return false
        }
        sessionCoordinator.updateProfile(freshProfile, resetSession = true)
        val freshPrefs = UiPreferences()
        val freshNet = NetworkSettings()
        _uiState.update { st ->
            st.copy(
                profile = freshProfile,
                savedRulesets = emptyList(),
                favorites = emptySet(),
                customGameNames = emptyMap(),
                pausedMatches = emptyList(),
                dealHistory = emptyList(),
                stats = LocalStatsSnapshot(),
                uiPrefs = freshPrefs,
                networkSettings = freshNet,
                screen = AppScreen.Home,
                activeTab = HomeTab.PLAY,
                discoveredLobbies = emptyList(),
                roomState = sessionCoordinator.roomState.value,
                leftTable = null,
                pendingInviteNotice = null,
                permissionNotice = null,
                selectedCardIds = emptySet(),
                tableValidationMessage = null,
                soloHintAsked = false,
                usbDirectIp = "",
                usbDirectStatus = "",
                activeLanHostDisplay = "",
                activeLanHostIp = "",
                activeLanHostPort = 0,
                activeSyncMode = null,
                seatConnections = null,
                lastTurnMessageCode = null,
                lastTurnShareText = null,
                pendingTurnSyncPrompt = false
            )
        }
        if (!webCopyErased) {
            reportStorageFailure(
                "Your profile and records are erased, but not the kept web version",
                java.io.IOException("its files couldn't be deleted. Try erasing again.")
            )
            return false
        }
        return true
    }

    fun updateUiPreferences(updated: UiPreferences) {
        repository.saveUiPreferences(updated)
        _uiState.update { it.copy(uiPrefs = updated) }
    }

    fun setTurnAlerts(on: Boolean) = updateUiPreferences(_uiState.value.uiPrefs.copy(turnAlerts = on))

    fun updateSystemLocale(systemLocaleTag: String) {
        if (systemLocaleTag.isNotBlank()) {
            _uiState.update { st ->
                val next = st.copy(systemLocaleTag = systemLocaleTag)
                (next.screen as? AppScreen.ActiveTable)?.controller?.localeTag = next.effectiveLocale.code
                next
            }
        }
    }

    fun setLanguageTag(languageTag: String) {
        val updated = _uiState.value.uiPrefs.copy(languageTag = languageTag)
        repository.saveUiPreferences(updated)
        _uiState.update { st ->
            val next = st.copy(uiPrefs = updated)
            (next.screen as? AppScreen.ActiveTable)?.controller?.localeTag = next.effectiveLocale.code
            next
        }
    }

    fun openLanguageDialog() {
        _uiState.update { it.copy(showLanguageDialog = true) }
    }

    fun dismissLanguageDialog() {
        _uiState.update { it.copy(showLanguageDialog = false) }
    }

    fun updateNetworkSettings(updated: NetworkSettings): Boolean {
        val prev = _uiState.value.networkSettings
        // Keep the stored data and the current settings if the encrypted store cannot be read or written.
        val saved = runCatching { repository.saveNetworkSettings(updated) }
        saved.exceptionOrNull()?.let { err ->
            reportStorageFailure("Could not save network settings", err)
            return false
        }
        _uiState.update { it.copy(networkSettings = updated) }
        val inLobbies = _uiState.value.screen == AppScreen.Home && _uiState.value.activeTab == HomeTab.LOBBIES
        if (prev.autoScanWifiAndBluetooth != updated.autoScanWifiAndBluetooth) {
            if (!updated.autoScanWifiAndBluetooth) {
                stopLobbyDiscovery()
            } else if (inLobbies) {
                onLobbiesTabEntered()
            }
        }
        if (prev.autoRefreshOnlineRooms != updated.autoRefreshOnlineRooms && inLobbies) {
            onLobbiesTabEntered()
        }
        return true
    }

    fun setAutoScanWifiAndBluetooth(enabled: Boolean) {
        updateNetworkSettings(_uiState.value.networkSettings.copy(autoScanWifiAndBluetooth = enabled))
    }

    fun setAutoRefreshOnlineRooms(enabled: Boolean) {
        updateNetworkSettings(_uiState.value.networkSettings.copy(autoRefreshOnlineRooms = enabled))
    }

    fun startGuidedPractice(preset: PresetMetadata, ruleset: Ruleset, recommendedOverlay: LearnerOverlayConfig) {
        val profile = _uiState.value.profile
        val controller = TutorialSessionController(preset).createGuidedPracticeController(
            localDisplayName = profile.displayName,
            localPeerId = profile.publicKeyHex,
            ruleset = ruleset
        ).also { it.localeTag = _uiState.value.effectiveLocale.code }
        _uiState.update {
            it.copy(
                screen = AppScreen.ActiveTable(
                    controller = controller,
                    coachMode = true,
                    recommendedOverlay = recommendedOverlay,
                    isNetworked = false
                ),
                tableTick = it.tableTick + 1,
                selectedCardIds = emptySet()
            )
        }
    }

    fun resumePausedMatch(paused: PausedMatchSnapshot) {
        val preset = registry.getPreset(paused.presetId) ?: return
        val rs = runCatching { RulesetCodec.fromShareCode(paused.rulesetCode) }.getOrDefault(preset.defaultRuleset)
        val profile = _uiState.value.profile
        val effectivePaused = if (paused.seats.isNotEmpty() && paused.seats.none { !it.isAi && it.peerId == profile.publicKeyHex }) {
            val humans = paused.seats.filter { !it.isAi }
            val rebindTarget = if (humans.size == 1) humans.first() else null
            if (rebindTarget != null) {
                val oldKey = rebindTarget.peerId
                paused.copy(
                    seats = paused.seats.map { seat ->
                        when {
                            seat.seatIndex == rebindTarget.seatIndex -> seat.copy(peerId = profile.publicKeyHex)
                            seat.aiRunnerPeerId == oldKey -> seat.copy(aiRunnerPeerId = profile.publicKeyHex)
                            else -> seat
                        }
                    }
                )
            } else {
                paused
            }
        } else {
            paused
        }
        val controller = runCatching {
            TableMatchController.fromPausedSnapshot(effectivePaused, preset, rs)
        }.getOrElse {
            _uiState.update { st ->
                st.copy(pausedMatchRestoreError = "Could not restore saved match: its move history isn't supported by this version.")
            }
            return
        }.also { it.localeTag = _uiState.value.effectiveLocale.code }
        if (controller.turnSequenceHighWaterMark > 0) {
            highestAcceptedReplySequenceByMatch[controller.matchId] = maxOf(
                highestAcceptedReplySequenceByMatch[controller.matchId] ?: 0,
                controller.turnSequenceHighWaterMark
            )
        }
        _uiState.update {
            it.copy(
                screen = AppScreen.ActiveTable(controller = controller, isNetworked = false),
                activeSyncMode = controller.playMode,
                tableTick = it.tableTick + 1,
                selectedCardIds = emptySet(),
                pausedMatchRestoreError = null
            )
        }
    }

    fun clearPausedMatchRestoreError() {
        _uiState.update { it.copy(pausedMatchRestoreError = null) }
    }

    fun hostP2pRoom(
        preset: PresetMetadata,
        ruleset: Ruleset,
        playMode: PlayMode,
        expectedSeats: Int,
        isPublic: Boolean = false,
        onReady: (() -> Unit)? = null,
        onFailed: ((String) -> Unit)? = null
    ): Boolean {
        cancelPendingJoin(clearProvisionalHost = false)
        val kind = transportKindFor(playMode)
        val requiresLiveTransport = kind in setOf(
            TransportChannelKind.INTERNET_WEBRTC,
            TransportChannelKind.LOCAL_LAN,
            TransportChannelKind.OFFLINE_NEARBY,
            TransportChannelKind.BLUETOOTH,
            TransportChannelKind.USB_DIRECT
        )
        val fairPlay = preset.fairPlayForSeatCount(expectedSeats)
        val starTopology = fairPlay == FairPlayMode.HOST_DEALT
        val attemptGen: Long
        val inActiveMatch: Boolean
        val state: AppUiState
        val code: String
        synchronized(roomOwnershipLock) {
            attemptGen = hostP2pAttemptGen.incrementAndGet()
            activeLobbySeatCount = expectedSeats
            state = _uiState.value
            inActiveMatch = state.screen is AppScreen.ActiveTable || sessionCoordinator.hasActiveMatch()
            val priorRoomState = sessionCoordinator.roomState.value
            if (!provisionalHostInFlight) {
                lastCommittedIsHost = priorRoomState.isHost
                lastCommittedHostPeerId = priorRoomState.hostPeerId
            }
            provisionalHostInFlight = requiresLiveTransport && transportFactory != null
            code = sessionCoordinator.hostRoom(
                preset = preset,
                ruleset = ruleset,
                expectedSeatCount = expectedSeats,
                transportKind = kind
            )
        }
        val hostErr = AtomicReference<String?>(null)
        val createdTransportRef = AtomicReference<PeerTransport?>(null)
        var startupReady = false
        var startupFailed = false

        fun cleanupFailedStartup(errMsg: String, stopTransport: Boolean): Boolean {
            var transportToStop: PeerTransport? = null
            val shouldCleanup = synchronized(roomOwnershipLock) {
                if (hostP2pAttemptGen.get() != attemptGen || startupFailed || startupReady) {
                    false
                } else {
                    startupFailed = true
                    provisionalHostInFlight = false
                    val matchActiveNow = inActiveMatch ||
                        _uiState.value.screen is AppScreen.ActiveTable ||
                        sessionCoordinator.hasActiveMatch()
                    if (matchActiveNow) {
                        // If a Match began after this lobby host attempt started, this device is its Hub;
                        // otherwise restore the last committed Hub identity before any provisional attempts.
                        val restoreHost = if (!inActiveMatch) true else lastCommittedIsHost
                        val restoreHostId = if (!inActiveMatch) state.profile.publicKeyHex else lastCommittedHostPeerId
                        sessionCoordinator.abortProvisionalHostRoom(
                            errorMessage = errMsg,
                            restoreIsHost = restoreHost,
                            restoreHostPeerId = restoreHostId
                        )
                    } else {
                        sessionCoordinator.leaveRoom()
                        sessionCoordinator.reportError(errMsg)
                    }
                    _uiState.update {
                        it.copy(
                            pendingInviteNotice = errMsg,
                            activeLanHostDisplay = "",
                            activeLanHostIp = "",
                            activeLanHostPort = 0,
                            usbDirectStatus = if (kind == TransportChannelKind.USB_DIRECT) errMsg else it.usbDirectStatus
                        )
                    }
                    syncRoomState()
                    transportToStop = createdTransportRef.get()
                    true
                }
            }
            if (!shouldCleanup) return false
            if (stopTransport) {
                transportToStop?.let { transportFactory?.stopTransportIfActive(it) }
            }
            notifyWebStateChanged()
            return true
        }

        val liveTransport = transportFactory?.hostTransport(
            kind = kind,
            profile = state.profile,
            settings = state.networkSettings,
            starTopology = starTopology,
            // A relay room keeps one spare place, as a mixed table's own rooms do: a Player the Hub lets
            // go may still be leaving when whoever takes their Seat joins.
            maxPeers = (if (kind == TransportChannelKind.INTERNET_WEBRTC) expectedSeats + 1 else expectedSeats).coerceIn(2, 32),
            isPublic = isPublic,
            presetId = preset.id,
            roomCode = code,
            onRoomReady = { serverRoomCode ->
                val accepted = synchronized(roomOwnershipLock) {
                    if (hostP2pAttemptGen.get() != attemptGen || startupFailed) {
                        false
                    } else {
                        startupReady = true
                        provisionalHostInFlight = false
                        lastCommittedIsHost = true
                        lastCommittedHostPeerId = state.profile.publicKeyHex
                        if (!serverRoomCode.isNullOrBlank() && serverRoomCode.length == 6) {
                            sessionCoordinator.hostRoom(
                                preset = preset,
                                ruleset = ruleset,
                                expectedSeatCount = expectedSeats,
                                transportKind = kind,
                                explicitRoomCode = serverRoomCode
                            )
                            syncRoomState()
                        }
                        if (kind == TransportChannelKind.LOCAL_LAN) {
                            val ip = LanSocketTransport.resolveLocalIpv4Address().orEmpty()
                            val port = transportFactory.activeLanBoundPort()
                            _uiState.update {
                                it.copy(
                                    activeLanHostIp = ip,
                                    activeLanHostPort = port,
                                    activeLanHostDisplay = if (ip.isNotBlank() && port > 0) "$ip:$port" else ""
                                )
                            }
                        } else if (kind == TransportChannelKind.USB_DIRECT) {
                            val ip = transportFactory.activeUsbBoundIp()
                                ?: UsbDirectTransport.detectUsbOnlyInterfaceIp()
                                ?: "127.0.0.1"
                            _uiState.update {
                                it.copy(
                                    usbDirectIp = ip,
                                    usbDirectPort = UsbDirectTransport.DEFAULT_USB_TCP_PORT,
                                    usbDirectStatus = "USB Direct hosting on $ip:${UsbDirectTransport.DEFAULT_USB_TCP_PORT}"
                                )
                            }
                        }
                        true
                    }
                }
                if (!accepted) return@hostTransport
                onReady?.invoke()
            },
            onError = { err ->
                hostErr.compareAndSet(null, err)
                var handleAsStartup = false
                var handlePostStartup = false
                synchronized(roomOwnershipLock) {
                    if (hostP2pAttemptGen.get() != attemptGen) return@synchronized
                    if (requiresLiveTransport && !startupReady) {
                        handleAsStartup = true
                    } else {
                        handlePostStartup = true
                        sessionCoordinator.reportError("Room ${sessionCoordinator.roomState.value.roomCode} local fallback: $err")
                        syncRoomState()
                    }
                }
                if (handleAsStartup) {
                    // Startup failed before the transport became ready (e.g. LAN NSD registration,
                    // Nearby advertising, or initial relay connect failed): tear down provisional
                    // room state and stop only this attempt's transport while preserving active
                    // match recovery state if in-match.
                    if (cleanupFailedStartup(err, stopTransport = true)) {
                        onFailed?.invoke(err)
                    }
                } else if (handlePostStartup) {
                    onFailed?.invoke(err)
                }
            }
        )
        var attached = false
        var needsStopAfterSyncFail = false
        var needsCleanupSync = false
        synchronized(roomOwnershipLock) {
            createdTransportRef.set(liveTransport)
            if (liveTransport != null && !startupFailed && hostP2pAttemptGen.get() == attemptGen) {
                sessionCoordinator.attachTransport(liveTransport, kind)
                attached = true
            } else if (transportFactory != null && requiresLiveTransport) {
                needsStopAfterSyncFail = liveTransport != null
                needsCleanupSync = !startupFailed && hostP2pAttemptGen.get() == attemptGen
            }
        }
        if (needsCleanupSync) {
            // Do not advertise a live room code when transport startup failed (e.g. USB port busy).
            val errMsg = hostErr.get() ?: "Unable to start ${kind.label} host"
            cleanupFailedStartup(errMsg, stopTransport = needsStopAfterSyncFail)
        } else if (needsStopAfterSyncFail && liveTransport != null) {
            transportFactory.stopTransportIfActive(liveTransport)
        }
        if (transportFactory == null) onReady?.invoke()
        syncRoomState()
        notifyWebStateChanged()
        return attached || transportFactory == null || !requiresLiveTransport
    }

    /** Players this Host can hand the lobby or Match to, as peer ID to name (empty when it can't be handed on). */
    fun hostTransferTargets(): Map<String, String> = sessionCoordinator.hostTransferTargets()

    /** Makes the Player [peerId] the Host. During a Match their device receives the whole table, cards included. */
    fun transferHost(peerId: String) {
        sessionCoordinator.clearError()
        sessionCoordinator.transferHostTo(peerId)
        syncRoomState()
    }

    /** This device's table, for passing a Match in progress to another Hub. */
    private val tableHandoverPort = object : TableHandoverPort {
        private fun table(): AppScreen.ActiveTable? = _uiState.value.screen as? AppScreen.ActiveTable

        override fun <T> underTableLocks(block: () -> T): T = withTableMoveLocks(block)

        // A per-player table and Wi-Fi browser guests depend on connections only this device has.
        override fun canMove(): Boolean = table()?.let { it.isNetworked && !it.controller.isSeatViewMirror } == true &&
            activeMixedHub == null && !_uiState.value.webHostRunning && localWebHostServer == null

        override fun pack(newHubPeerId: String): HubHandover.PackedTable? =
            table()?.takeIf { canMove() }?.let { HubHandover.pack(it.controller, newHubPeerId, sessionCoordinator.roomState.value.spectators) }

        private fun unpack(message: TableMessage.TableHandover): TableMatchController? {
            val shown = table()?.controller?.takeIf { it.isSeatViewMirror && it.matchId == message.matchId } ?: return null
            return HubHandover.unpack(message, registry, shown.playMode)?.takeIf { it.matchId == shown.matchId }
        }

        override fun fingerprintOf(message: TableMessage.TableHandover): String? =
            unpack(message)?.let { table -> runCatching { HubHandover.fingerprint(table) }.getOrNull() }

        override fun becomeHub(message: TableMessage.TableHandover): Boolean {
            replaceHandedTable(unpack(message) ?: return false)
            return true
        }

        override fun becomeGuest() {
            val hosted = table()?.controller ?: return
            val mySeat = hosted.seats.firstOrNull { !it.isAi && it.peerId == _uiState.value.profile.publicKeyHex }?.seatIndex ?: SeatViews.SPECTATOR
            replaceHandedTable(SeatViews.guestTable(null, SeatViews.forSeat(hosted, mySeat), hosted.playMode))
            // Its saved copy could start a second version of a Match that goes on elsewhere.
            if (_uiState.value.pausedMatches.any { it.matchId == hosted.matchId }) deletePausedMatch(hosted.matchId)
        }

        override fun tell(message: String) = showTableValidationMessage(message)
    }

    init {
        sessionCoordinator.tableHandover = tableHandoverPort
    }

    /** Shows [table] in place of this Match's table, which is moving to or from this device. */
    private fun replaceHandedTable(table: TableMatchController) {
        table.localeTag = _uiState.value.effectiveLocale.code
        lastSentSeatViews.clear()
        sessionCoordinator.updateActiveMatchContext(table.matchId, table.seats)
        _uiState.update {
            val screen = it.screen as? AppScreen.ActiveTable ?: return@update it
            it.copy(
                screen = screen.copy(controller = table),
                tableTick = it.tableTick + 1,
                selectedCardIds = emptySet(),
                tableValidationMessage = null
            )
        }
    }

    fun leaveP2pRoom() {
        cancelPendingJoin()
        sessionCoordinator.handOffBeforeLeaving()
        synchronized(roomOwnershipLock) {
            provisionalHostInFlight = false
            lastCommittedIsHost = false
            lastCommittedHostPeerId = ""
            hostP2pAttemptGen.incrementAndGet()
            sessionCoordinator.leaveRoom()
            mixedHub = null
            mixedJoinInfo.clear()
            failedSeatTransports.clear()
            _uiState.update {
                it.copy(
                    seatConnections = null,
                    leftTable = null,
                    activeLanHostDisplay = "",
                    activeLanHostIp = "",
                    activeLanHostPort = 0,
                    usbDirectStatus = ""
                )
            }
            syncRoomState()
        }
        transportFactory?.stopActiveTransport()
        notifyWebStateChanged()
    }

    fun startMatch(preset: PresetMetadata, ruleset: Ruleset, playMode: PlayMode, seats: List<Seat>) {
        val matchId = "mcg-${UUID.randomUUID().toString().take(8)}"
        val isNetworked = playMode.isLiveNetworked
        val isAsync = playMode.isAsyncTurnExchange
        val webHostActive = localWebHostServer?.isRunning == true ||
            _uiState.value.webHostRunning ||
            playMode == PlayMode.LOCAL_WEB_HOST
        val webPlayers = if (webHostActive) _uiState.value.webHostPlayers else emptyMap()

        // Reserve browser-joined seats first (when Browser Host is active) so P2P peers and
        // browser guests never collide or overwrite each other (#08).
        val webReservedIndices = mutableSetOf<Int>()
        val seatsWithWeb = if (webPlayers.isNotEmpty()) {
            seats.map { s ->
                val webName = webPlayers[s.seatIndex]
                if (webName != null && s.seatIndex > 0) {
                    webReservedIndices += s.seatIndex
                    s.copy(peerId = "web-seat-${s.seatIndex}", displayName = webName, isAi = false)
                } else s
            }
        } else {
            seats
        }

        val connectedPeers = if (isNetworked) {
            // Someone who dropped out of the lobby (a replaced Host, say) gets no Seat they aren't here to play.
            sessionCoordinator.roomState.value.let { it.connectedPeers - it.disconnectedPeerIds }
        } else {
            emptyMap()
        }
        val mergedSeats = if (isNetworked && connectedPeers.size > 1) {
            mergeConnectedPeersIntoSeats(
                seats = seatsWithWeb,
                connectedPeers = connectedPeers,
                startingChips = ruleset.startingPlayChips,
                reservedSeatIndices = webReservedIndices
            )
        } else {
            seatsWithWeb
        }

        val usedBotNames = mutableSetOf<String>()
        val finalSeats = mergedSeats.mapIndexed { idx, seat ->
            if (seat.isAi) {
                val botName = if (BotIdentityCatalog.isBotDisplayName(seat.displayName) && usedBotNames.add(seat.displayName)) {
                    seat.displayName
                } else {
                    BotIdentityCatalog.nextRandomBotName(excludeNames = usedBotNames).also { usedBotNames += it }
                }
                seat.copy(displayName = botName, aiRunnerPeerId = seat.aiRunnerPeerId ?: _uiState.value.profile.publicKeyHex)
            } else {
                seat.copy(displayName = BotIdentityCatalog.sanitizeHumanName(seat.displayName, fallback = "Player ${idx + 1}"))
            }
        }
        val humanCount = finalSeats.count { !it.isAi }
        val effectivePlayMode = when {
            isNetworked || isAsync || playMode == PlayMode.SPLIT_TABLE -> playMode
            humanCount >= 2 -> PlayMode.PASS_AND_PLAY
            else -> PlayMode.SOLO_AI
        }
        val initialSeed = nextNonZeroSeed()
        val controller = TableMatchController(
            matchId = matchId,
            preset = preset,
            ruleset = ruleset,
            playMode = effectivePlayMode,
            seats = finalSeats,
            explicitInitialSeed = initialSeed
        ).also { it.localeTag = _uiState.value.effectiveLocale.code }
        sessionCoordinator.updateActiveMatchContext(matchId, finalSeats)
        val ownKey = _uiState.value.profile.publicKeyHex
        if (isNetworked && sessionCoordinator.roomState.value.let { it.isHost && it.hostPeerId == ownKey }) {
            // This device created the Match as its Hub: a later failed host attempt must roll back to that.
            synchronized(roomOwnershipLock) {
                lastCommittedIsHost = true
                lastCommittedHostPeerId = ownKey
            }
        }
        if (isNetworked && sessionCoordinator.roomState.value.isActive) {
            sessionCoordinator.broadcastLobbyStart(
                matchId = matchId,
                preset = preset,
                ruleset = ruleset,
                seats = finalSeats
            )
            syncRoomState()
        }
        _uiState.update {
            it.copy(
                screen = AppScreen.ActiveTable(controller = controller, isNetworked = isNetworked),
                activeSyncMode = effectivePlayMode,
                seatConnections = null,
                tableTick = it.tableTick + 1,
                selectedCardIds = emptySet(),
                pendingTurnSyncPrompt = false,
                lastTurnMessageCode = null,
                lastTurnShareText = null
            )
        }
        if (isAsync) {
            refreshTurnSyncPacket(controller, lastActionSummary = "Deal #1 started")
        }
        notifyWebStateChanged()
    }

    // --- Per-Player Seat Connections (mixed tables) ---

    private var mixedHub: MixedSeatHub? = null
    private val mixedJoinInfo = ConcurrentHashMap<TransportChannelKind, String>()
    /** Transports a mixed table needs that failed to start; kept apart from the members that did. */
    private val failedSeatTransports: MutableSet<TransportChannelKind> = ConcurrentHashMap.newKeySet()

    /** The mixed table's Hub state while one is on screen on this device. */
    private val activeMixedHub: MixedSeatHub?
        get() {
            val hub = mixedHub ?: return null
            val st = _uiState.value
            val onScreen = (st.screen as? AppScreen.ActiveTable)?.controller?.matchId
            // The Hub belongs to the match that created it; another match on screen has no Seat Connections.
            return hub.takeIf { st.seatConnections != null && (onScreen == null || onScreen == it.matchId) }
        }

    /** Connections the lobby offers each human Seat for [preset] on Android. */
    fun seatConnectionChoices(preset: PresetMetadata): List<com.cardgames.core.multiplayer.ConnectionKind> =
        MixedSeatHub.androidChoices(preset.playTempo).filter {
            it != com.cardgames.core.multiplayer.ConnectionKind.SPLIT_TABLE &&
                MixedSeatHub.liveTransportFor(it)?.let(_uiState.value.radios::supports) != false
        }

    /** Why this per-player table can't start (no human, a connection too slow for the game, ...), or null. */
    fun validateSeatConnections(
        preset: PresetMetadata,
        seats: List<Seat>,
        seatConnections: Map<Int, com.cardgames.core.multiplayer.ConnectionKind>
    ): String? {
        val humanSeats = seats.filter { !it.isAi }.map { it.seatIndex }.toSet()
        val aiSeats = seats.filter { it.isAi }.map { it.seatIndex }.toSet()
        if (0 !in humanSeats) return "Seat 1 is this device's Player and must be human."
        val connections = seatConnections.filterKeys { it in humanSeats }.toMutableMap()
        connections[0] = MixedSeatHub.hubSeatKind(preset.playTempo)
        val problems = com.cardgames.core.multiplayer.SeatConnectionPolicy.validate(humanSeats, aiSeats, connections, preset.playTempo)
        if (problems.isNotEmpty()) return problems.first().message
        if (connections.any { (seat, kind) -> seat != 0 && kind !in seatConnectionChoices(preset) && kind != com.cardgames.core.multiplayer.ConnectionKind.PASS_AND_PLAY }) {
            return "One of those connections isn't available on Android for this game."
        }
        return null
    }

    /**
     * Starts a Match where each human Player has their own Seat Connection. Seat 0 is this device's
     * Player. Returns why the table can't start, or null once it has.
     */
    fun startMatchWithSeatConnections(
        preset: PresetMetadata,
        ruleset: Ruleset,
        seats: List<Seat>,
        seatConnections: Map<Int, com.cardgames.core.multiplayer.ConnectionKind>
    ): String? {
        validateSeatConnections(preset, seats, seatConnections)?.let { return it }
        val humanSeats = seats.filter { !it.isAi }.map { it.seatIndex }.toSet()
        val connections = seatConnections.filterKeys { it in humanSeats }.toMutableMap()
        connections[0] = MixedSeatHub.hubSeatKind(preset.playTempo)
        if (!MixedSeatHub.isMixed(connections)) {
            startMatch(preset, ruleset, if (humanSeats.size >= 2) PlayMode.PASS_AND_PLAY else PlayMode.SOLO_AI, seats)
            return null
        }

        val hub = MixedSeatHub(connections, preset.playTempo)
        mixedHub = hub
        mixedJoinInfo.clear()
        failedSeatTransports.clear()
        // Browser Players who registered in the lobby already hold their Seats: they aren't waiting.
        synchronized(browserTokenToSeat) {
            browserTokenToSeat.values.forEach { (seat, _) -> hub.markBrowserJoined(seat) }
        }
        val composite = ensureHubComposite(preset, ruleset, seats.size, hub)
        // A reused table's last Match may have pinned keys to connections: this Match binds afresh.
        composite.clearPins()
        startRequiredSeatTransports(hub, composite, preset)

        // Players already in the room take the Seats that match the connection they came in on.
        val me = _uiState.value.profile
        val room = sessionCoordinator.roomState.value
        val usedBotNames = mutableSetOf<String>()
        var built = seats.map { seat ->
            when {
                seat.isAi -> {
                    val botName = if (BotIdentityCatalog.isBotDisplayName(seat.displayName) && usedBotNames.add(seat.displayName)) {
                        seat.displayName
                    } else {
                        BotIdentityCatalog.nextRandomBotName(excludeNames = usedBotNames).also { usedBotNames += it }
                    }
                    seat.copy(displayName = botName, aiRunnerPeerId = me.publicKeyHex)
                }
                seat.seatIndex == 0 -> seat.copy(
                    peerId = me.publicKeyHex,
                    displayName = BotIdentityCatalog.sanitizeHumanName(seat.displayName, fallback = me.displayName)
                )
                else -> seat.copy(
                    peerId = hub.placeholderPeerId(seat.seatIndex),
                    displayName = BotIdentityCatalog.sanitizeHumanName(seat.displayName, fallback = "Player ${seat.seatIndex + 1}")
                )
            }
        }
        // Seats claimed in the lobby are bound first, and only to the Seat claimed, so a guest who
        // connected later still gets the Seat they picked and an unfit claim can't take another
        // guest's. Everyone left then takes the lowest waiting Seat on their connection.
        val claimedBy = room.claimedSeats.entries.associate { (seat, peer) -> peer to seat }
        val guests = room.connectedPeers.filterKeys { it != me.publicKeyHex }
        val bound = HashSet<String>()
        fun bind(peerId: String, name: String, preferred: Int?, fallback: Boolean) {
            val seatIdx = hub.bindLivePeer(peerId, composite.kindOf(peerId), preferredSeat = preferred, fallback = fallback) ?: return
            pinSeatRoute(composite, hub, seatIdx, peerId)
            bound += peerId
            built = built.map { if (it.seatIndex == seatIdx) it.copy(peerId = peerId, displayName = name) else it }
        }
        for ((peerId, name) in guests) claimedBy[peerId]?.let { bind(peerId, name, it, fallback = false) }
        for ((peerId, name) in guests) if (peerId !in bound) bind(peerId, name, null, fallback = true)

        val matchId = "mcg-${UUID.randomUUID().toString().take(8)}"
        val initialSeed = nextNonZeroSeed()
        val controller = TableMatchController(
            matchId = matchId,
            preset = preset,
            ruleset = ruleset,
            playMode = MixedSeatHub.controllerPlayMode(connections),
            seats = built,
            explicitInitialSeed = initialSeed
        ).also { it.localeTag = _uiState.value.effectiveLocale.code }
        hub.matchId = matchId
        controller.screenSharingSeats = hub.localSeats()
        sessionCoordinator.updateActiveMatchContext(matchId, built)
        sessionCoordinator.broadcastLobbyStart(
            matchId = matchId,
            preset = preset,
            ruleset = ruleset,
            seats = built
        )
        _uiState.update {
            it.copy(
                screen = AppScreen.ActiveTable(controller = controller, isNetworked = true),
                activeSyncMode = controller.playMode,
                tableTick = it.tableTick + 1,
                selectedCardIds = emptySet(),
                pendingTurnSyncPrompt = false,
                lastTurnMessageCode = null,
                lastTurnShareText = null,
                roomState = sessionCoordinator.roomState.value,
                seatConnections = seatConnectionsView(hub, controller)
            )
        }
        afterMixedTableChange()
        notifyWebStateChanged()
        return null
    }

    /** Makes sure this device hosts a room whose transport can carry several connections at once. */
    private fun ensureHubComposite(
        preset: PresetMetadata,
        ruleset: Ruleset,
        seatCount: Int,
        hub: MixedSeatHub
    ): CompositePeerTransport {
        val room = sessionCoordinator.roomState.value
        val primaryKind = hub.requiredTransports().firstOrNull { it != TransportChannelKind.LOCAL_WEB_HOST }
            ?: room.transportKind
        if (!room.isActive || !room.isHost) {
            sessionCoordinator.hostRoom(preset = preset, ruleset = ruleset, expectedSeatCount = seatCount, transportKind = primaryKind)
        }
        val existing = sessionCoordinator.activeTransport()
        if (existing is CompositePeerTransport) return existing
        val composite = CompositePeerTransport(_uiState.value.profile.publicKeyHex)
        if (existing != null) {
            // A relay room hosted from the lobby is a star only for Host-Dealt tables (see hostP2pRoom).
            val roomKind = sessionCoordinator.roomState.value.transportKind
            val star = roomKind != TransportChannelKind.INTERNET_WEBRTC ||
                preset.fairPlayForSeatCount(seatCount) == FairPlayMode.HOST_DEALT
            composite.addMember(roomKind, existing, star)
        }
        sessionCoordinator.attachTransport(composite, sessionCoordinator.roomState.value.transportKind)
        return composite
    }

    /** Starts every live transport the table's Seats need that isn't running yet. */
    private fun startRequiredSeatTransports(hub: MixedSeatHub, composite: CompositePeerTransport, preset: PresetMetadata) {
        for (kind in hub.requiredTransports()) startSeatTransport(kind, hub, composite, preset)
    }

    /**
     * Starts the Hub's side of [kind] for a mixed table, unless it is already running. A start that
     * failed earlier is retried: its member is replaced, and the other connections keep running.
     */
    private fun startSeatTransport(kind: TransportChannelKind, hub: MixedSeatHub, composite: CompositePeerTransport, preset: PresetMetadata) {
        val state = _uiState.value
        if (kind == TransportChannelKind.LOCAL_WEB_HOST) {
            val retrying = failedSeatTransports.remove(kind)
            if (retrying || localWebHostServer?.isRunning != true) startLocalWebHost(appContext)
            return
        }
        val retrying = failedSeatTransports.remove(kind)
        if (composite.member(kind) != null && !retrying) {
            recordJoinInfo(kind, null)
            return
        }
        if (retrying) composite.removeMember(kind)
        mixedJoinInfo.remove(kind)
        val factory = transportFactory ?: return
        var failedDuringStart = false
        val started = factory.hostAdditionalTransport(
            kind = kind,
            profile = state.profile,
            settings = state.networkSettings,
            maxPeers = (hub.connections().size + 2).coerceIn(2, 32), // one spare place while a let-go Player leaves
            presetId = preset.id,
            roomCode = sessionCoordinator.roomState.value.roomCode,
            onRoomReady = { code -> recordJoinInfo(kind, code) },
            onError = { err ->
                failedDuringStart = true
                // Also reached later if advertising fails after the start: that member can't take guests.
                failedSeatTransports += kind
                mixedJoinInfo[kind] = "Couldn't start: $err"
                refreshSeatConnectionsView()
            }
        )
        // Rooms this Hub opens for a mixed table are stars: guests reach only the Hub.
        if (started != null && !failedDuringStart) composite.addMember(kind, started, star = true)
        if (started == null) failedSeatTransports += kind
        refreshSeatConnectionsView()
    }

    /** Tries again every connection of this mixed table that failed to start (after granting a permission, say). */
    fun retryFailedSeatConnections() {
        val hub = activeMixedHub ?: return
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        if (!sessionCoordinator.roomState.value.isHost) return
        val composite = sessionCoordinator.activeTransport() as? CompositePeerTransport ?: return
        val required = hub.requiredTransports()
        for (kind in failedSeatTransports.toList()) {
            if (kind in required) startSeatTransport(kind, hub, composite, active.controller.preset)
            else failedSeatTransports.remove(kind)
        }
        refreshSeatConnectionsView()
    }

    /** What a joining Player needs to find this table on [kind]. */
    private fun recordJoinInfo(kind: TransportChannelKind, serverRoomCode: String?) {
        val roomCode = sessionCoordinator.roomState.value.roomCode
        val info = when (kind) {
            TransportChannelKind.INTERNET_WEBRTC -> "Room code ${serverRoomCode?.takeIf { it.isNotBlank() } ?: mixedJoinInfo[kind]?.removePrefix("Room code ") ?: roomCode}"
            TransportChannelKind.LOCAL_LAN -> {
                val ip = LanSocketTransport.resolveLocalIpv4Address().orEmpty()
                val port = transportFactory?.activeLanBoundPort() ?: 0
                if (ip.isNotBlank() && port > 0) "Table $roomCode at $ip:$port" else "Table $roomCode on this Wi-Fi"
            }
            TransportChannelKind.OFFLINE_NEARBY -> "Nearby table $roomCode"
            TransportChannelKind.BLUETOOTH -> "Bluetooth table $roomCode"
            TransportChannelKind.USB_DIRECT -> {
                val ip = transportFactory?.activeUsbBoundIp() ?: UsbDirectTransport.detectUsbOnlyInterfaceIp() ?: "127.0.0.1"
                "USB $ip:${UsbDirectTransport.DEFAULT_USB_TCP_PORT}"
            }
            else -> return
        }
        mixedJoinInfo[kind] = info
        refreshSeatConnectionsView()
    }

    private fun seatConnectionsView(hub: MixedSeatHub, controller: TableMatchController): SeatConnectionsView {
        val connected = sessionCoordinator.activeTransport()?.connectedPeerIds().orEmpty()
        val webInfo = _uiState.value.webHostUrl.takeIf { it.isNotBlank() }?.let { url ->
            val pin = _uiState.value.webHostPin
            if (pin.isNotBlank()) "$url (PIN $pin)" else url
        }
        val joinInfo = mixedJoinInfo.toMap() + (webInfo?.let { mapOf(TransportChannelKind.LOCAL_WEB_HOST to it) } ?: emptyMap())
        return SeatConnectionsView(
            connections = hub.connections(),
            pending = hub.connections().keys.mapNotNull { s -> hub.pendingSwitchFor(s)?.let { s to it } }.toMap(),
            statuses = hub.connections().keys.associateWith { s ->
                hub.statusOf(s, botHeld = s in controller.botHeldSeats, connectedPeers = connected)
            },
            choices = seatConnectionChoices(controller.preset),
            joinInfo = hub.connections().mapNotNull { (s, kind) ->
                MixedSeatHub.liveTransportFor(kind)?.let { t -> joinInfo[t]?.let { s to it } }
            }.toMap(),
            turnCodeSeats = hub.turnCodeSeats(),
            localSeats = hub.localSeats(),
            waitingSeats = hub.awaitingSeats(),
            ownedWaitingSeats = hub.releasableSeats(),
            failedSeats = hub.connections().filterValues { kind -> MixedSeatHub.liveTransportFor(kind)?.let { it in failedSeatTransports } == true }.keys
        )
    }

    /** Brings the list of connections up to date before it opens. A relay room that is gone can be opened again there. */
    fun checkSeatConnections() {
        if (_uiState.value.roomState.link == RelayLinkState.LOST) failedSeatTransports += TransportChannelKind.INTERNET_WEBRTC
        refreshSeatConnectionsView()
    }

    private fun refreshSeatConnectionsView() {
        val hub = activeMixedHub ?: return
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        _uiState.update { it.copy(seatConnections = seatConnectionsView(hub, active.controller)) }
    }

    /**
     * Asks to move [seatIndex] to another connection. It happens now at a Safe Point (not this
     * Player's turn, or between Deals), otherwise as soon as one is reached. Returns a refusal or null.
     */
    fun requestSeatConnectionSwitch(seatIndex: Int, to: com.cardgames.core.multiplayer.ConnectionKind): String? {
        val hub = activeMixedHub ?: return "This table doesn't use per-player connections."
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return null
        if (!sessionCoordinator.roomState.value.isHost) return "Only the Hub can change connections."
        if (to !in seatConnectionChoices(active.controller.preset)) return "That connection isn't offered for this game."
        // The switch and the rebuild it causes are one step: no move lands on the table in between.
        val ev = withTableMoveLocks {
            val snap = ((_uiState.value.screen as? AppScreen.ActiveTable)?.controller ?: active.controller).snapshot()
            val atSafePoint = com.cardgames.core.multiplayer.ConnectionSwitchCoordinator.isSafePoint(
                hub.tempo, seatIndex, snap.activeSeatIndex, snap.dealComplete
            )
            hub.requestSwitch(seatIndex, to, atSafePoint, System.currentTimeMillis()).also { handleSeatConnectionEvents(listOf(it)) }
        }
        refreshSeatConnectionsView()
        return (ev as? com.cardgames.core.multiplayer.ConnectionEvent.SwitchRefused)?.reason?.message
    }

    private fun handleSeatConnectionEvents(events: List<com.cardgames.core.multiplayer.ConnectionEvent>) {
        // Locks in the table's order (remote moves, browser moves, then the takeover timers), so the
        // rebuild below can't lose a move made on the old table and no two paths wait on each other.
        withTableMoveLocks { handleSeatConnectionEventsLocked(events) }
    }

    /**
     * Holds off remote and browser moves while [block] runs. Always taken in this order: a remote move
     * holds the first lock and a browser move the second when they reach a Safe Point and come back here.
     */
    private fun <T> withTableMoveLocks(block: () -> T): T =
        sessionCoordinator.withSeatMoveLock { synchronized(browserTokenToSeat) { block() } }

    private fun handleSeatConnectionEventsLocked(events: List<com.cardgames.core.multiplayer.ConnectionEvent>) {
        val hub = activeMixedHub ?: return
        for (ev in events) {
            if (ev !is com.cardgames.core.multiplayer.ConnectionEvent.SwitchApplied) continue
            val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
            val seat = ev.seatIndex
            val browserKind = com.cardgames.core.multiplayer.ConnectionKind.WIFI_BROWSER_HOST
            if (ev.from == browserKind && hub.isHeldForItsPlayer(seat)) {
                // The browser Player's token is the only proof of who they are: park it, so switching the
                // Seat back to the Browser Host returns it to the same browser instead of stranding them.
                parkBrowserReservations(seat)
            } else {
                revokeBrowserReservations(seat)
            }
            // Only a Seat still kept for its Player gets its parked token back. If a Browser Host stop
            // threw the token away, nothing proves who its Player is: it stays kept until the Hub's
            // Player hands it on, since the table PIN alone admits a Guest, not that Player (ADR 0001).
            if (ev.to == browserKind && hub.isHeldForItsPlayer(seat) && unparkBrowserReservations(seat)) {
                hub.returnToItsBrowserPlayer(seat)
            }
            // The former owner's grace timer mustn't hand the Seat to an AI after it moved on. The
            // reassignment runs under the timer's lock, so a timer already deciding sees the new owner.
            val rebuilt = sessionCoordinator.withTakeoverLock {
                active.controller.seats.firstOrNull { it.seatIndex == seat }?.peerId
                    ?.takeIf { it.isNotBlank() }?.let {
                        sessionCoordinator.cancelPendingTakeover(it)
                        // Its Player may now be admitted on the Seat's new connection.
                        (sessionCoordinator.activeTransport() as? CompositePeerTransport)?.unpinRoute(it)
                    }
                val placeholder = hub.placeholderPeerId(seat)
                rebuildMixedSeats(active) { s -> if (s.seatIndex == seat) s.copy(peerId = placeholder) else s }.also {
                    // The Seat is held for its Player (no AI moves) until their new connection reports in.
                    it.setSeatBotTakeover(seat, false)
                }
            }
            val nowLive = MixedSeatHub.liveTransportFor(ev.to)
            if (nowLive != null) {
                (sessionCoordinator.activeTransport() as? CompositePeerTransport)?.let { composite ->
                    startRequiredSeatTransports(hub, composite, rebuilt.preset)
                }
            }
            val name = rebuilt.seats.firstOrNull { it.seatIndex == seat }?.displayName ?: "Seat ${seat + 1}"
            val notice = when {
                ev.to.isLocal -> "$name now plays on this screen. Hand the device over before they look."
                hub.isTurnCodeSeat(seat) -> "$name now plays by turn code."
                ev.to == com.cardgames.core.multiplayer.ConnectionKind.WIFI_BROWSER_HOST && hub.ownerOf(seat) != null ->
                    // A browser can't prove it is the same Player's device, so the PIN alone doesn't give it the Seat.
                    "$name now plays in a browser. When they have opened the table link, tap \"Let someone else take this Seat\" so their browser can take it."
                else -> "$name now plays over ${ev.to.label}. Their Seat waits for them to join, or you can let an AI hold it."
            }
            // Everyone learns the Seat's new owner; the old device stops speaking for it.
            publishSeatViews(resendAll = true)
            _uiState.update { it.copy(pendingInviteNotice = notice) }
        }
    }

    /** Browser tokens (and names) of Seats kept for their browser Player while on another connection. */
    private val parkedBrowserTokens = ConcurrentHashMap<Int, Pair<Map<String, Pair<Int, String>>, String?>>()

    private fun parkBrowserReservations(seat: Int) {
        synchronized(browserTokenToSeat) {
            val tokens = browserTokenToSeat.filterValues { it.first == seat }
            browserTokenToSeat.keys.removeAll(tokens.keys)
            parkedBrowserTokens[seat] = tokens to _uiState.value.webHostPlayers[seat]
        }
        _uiState.update { it.copy(webHostPlayers = it.webHostPlayers - seat) }
        notifyWebStateChanged()
    }

    /** Gives a parked Seat's tokens back to the Browser Host. Returns whether any came back. */
    private fun unparkBrowserReservations(seat: Int): Boolean {
        val (tokens, name) = synchronized(browserTokenToSeat) {
            parkedBrowserTokens.remove(seat)?.also { browserTokenToSeat.putAll(it.first) }
        } ?: return false
        if (tokens.isEmpty()) return false
        if (name != null) _uiState.update { it.copy(webHostPlayers = it.webHostPlayers + (seat to name)) }
        notifyWebStateChanged()
        return true
    }

    /** A Seat that changed connection drops its browser token, so an old token can't skip the join PIN later. */
    private fun revokeBrowserReservations(seat: Int) {
        synchronized(browserTokenToSeat) {
            browserTokenToSeat.entries.removeAll { it.value.first == seat }
        }
        _uiState.update { it.copy(webHostPlayers = it.webHostPlayers - seat) }
        notifyWebStateChanged()
    }

    /** Rebuilds the table with changed Seats (same seed and moves), keeping this screen's Seats. */
    private fun rebuildMixedSeats(active: AppScreen.ActiveTable, change: (Seat) -> Seat): TableMatchController =
        // The takeover lock too (last, in the usual order): a grace timer that holds a Seat for an AI
        // waits for the new table, so its hold lands there instead of on the table being replaced.
        withTableMoveLocks { sessionCoordinator.withTakeoverLock { rebuildMixedSeatsLocked(active, change) } }

    private fun rebuildMixedSeatsLocked(active: AppScreen.ActiveTable, change: (Seat) -> Seat): TableMatchController {
        val hub = activeMixedHub
        // The table on screen now: an earlier rebuild may have replaced the one [active] saw.
        val current = (_uiState.value.screen as? AppScreen.ActiveTable)?.controller
            ?.takeIf { it.matchId == active.controller.matchId } ?: active.controller
        val base = current.exportResyncState(spectators = sessionCoordinator.roomState.value.spectators)
        val changed = base.copy(seats = base.seats.map(change))
        val rebuilt = runCatching { TableMatchController.fromResyncState(changed, current.preset, current.playMode) }.getOrNull()
            ?: return current
        rebuilt.localeTag = current.localeTag
        // An approved rule change waiting for the next deal isn't in the resync state: keep it.
        rebuilt.carryPendingRulesetFrom(current)
        rebuilt.copyPendingChoicesFrom(current)
        if (hub != null) {
            // Keep the hand on show and any owed handoff, so a Seat that just left the screen triggers one.
            rebuilt.continueScreenViewFrom(current, hub.localSeats())
        }
        sessionCoordinator.updateActiveMatchContext(rebuilt.matchId, rebuilt.seats)
        _uiState.update { st ->
            val screen = st.screen as? AppScreen.ActiveTable
            if (screen?.controller !== current) st
            else st.copy(screen = screen.copy(controller = rebuilt), tableTick = st.tableTick + 1)
        }
        return rebuilt
    }

    /** Lets an AI play a Seat that is still waiting for its Player's device, or hands it back. */
    fun letAiHoldSeat(seatIndex: Int, holding: Boolean) {
        val hub = activeMixedHub ?: return
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        if (!sessionCoordinator.roomState.value.isHost || seatIndex !in hub.awaitingSeats()) return
        sessionCoordinator.withTakeoverLock { active.controller.setSeatBotTakeover(seatIndex, holding) }
        sessionCoordinator.broadcastBotTakeover(active.controller.matchId, seatIndex, botHolding = holding)
        _uiState.update { it.copy(tableTick = it.tableTick + 1) }
        refreshSeatConnectionsView()
        notifyWebStateChanged()
    }

    /**
     * The Hub's Player lets someone else take [seatIndex], which is waiting for a Player who switched
     * connections: the next device or browser to join it takes the Seat. The PIN or room code alone
     * never hands a Player's Seat to someone else.
     */
    fun releaseMixedSeat(seatIndex: Int) {
        val hub = activeMixedHub ?: return
        if (_uiState.value.screen !is AppScreen.ActiveTable) return
        if (!sessionCoordinator.roomState.value.isHost) return
        // One step under the table locks: a switch back to the Browser Host can't return the parked
        // token midway, and the former Player's key loses the Seat on the Hub, the table and the
        // session together, so a reconnect in between can't still see the Seat's hand or move for it.
        val released = withTableMoveLocks {
            sessionCoordinator.withTakeoverLock {
                hub.releaseSeat(seatIndex)?.also { key ->
                    // The Hub handed the Seat on: its former browser Player's parked token no longer returns it.
                    parkedBrowserTokens.remove(seatIndex)
                    if (key.isNotEmpty()) {
                        sessionCoordinator.cancelPendingTakeover(key)
                        (sessionCoordinator.activeTransport() as? CompositePeerTransport)?.unpinRoute(key)
                        (_uiState.value.screen as? AppScreen.ActiveTable)?.let { active ->
                            val placeholder = hub.placeholderPeerId(seatIndex)
                            rebuildMixedSeatsLocked(active) { s ->
                                if (s.seatIndex == seatIndex && s.peerId == key) s.copy(peerId = placeholder) else s
                            }
                        }
                    }
                }
            }
        } ?: return
        if (released.isNotEmpty()) publishSeatViews(resendAll = true)
        refreshSeatConnectionsView()
        notifyWebStateChanged()
    }

    /**
     * Ties a seated Player's key to the connection its Seat was admitted on, so a greeting claiming the
     * same key on another connection can't move for the Seat or receive its private view.
     */
    private fun pinSeatRoute(composite: CompositePeerTransport, hub: MixedSeatHub, seat: Int, peerId: String) {
        val kind = MixedSeatHub.liveTransportFor(hub.connectionOf(seat)) ?: composite.kindOf(peerId) ?: return
        composite.pinRoute(peerId, kind)
    }

    /** A device said hello to the Hub of a mixed table: give it its Seat if one is waiting for it. False if none is. */
    private fun handlePeerGreetedOnMixedTable(peerId: String, displayName: String): Boolean {
        val hub = activeMixedHub ?: return false
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        if (!sessionCoordinator.roomState.value.isHost || peerId == _uiState.value.profile.publicKeyHex) return false
        val composite = sessionCoordinator.activeTransport() as? CompositePeerTransport
        // Binding the Seat and rebuilding the table with its new Player are one step for movers.
        // A drop is accepted under the takeover lock too, so one that lands after the greeting can't
        // slip in before the bind: then the Seat stays waiting (with its hold) instead of going to
        // a Player who is already gone and whom no grace timer is watching.
        val (seat, rebuilt, isNew) = withTableMoveLocks {
            sessionCoordinator.withTakeoverLock {
                if (!sessionCoordinator.reachesAsPlayerNow(peerId)) return@withTakeoverLock null
                val seat = hub.bindLivePeer(peerId, composite?.kindOf(peerId)) ?: return@withTakeoverLock null
                composite?.let { pinSeatRoute(it, hub, seat, peerId) }
                // Someone back after a lost connection finds the table as it is.
                val current = (_uiState.value.screen as? AppScreen.ActiveTable)?.controller
                val back = current?.takeIf { it.seats.any { s -> s.seatIndex == seat && s.peerId == peerId && s.displayName == displayName } }
                val rebuilt = back ?: rebuildMixedSeats(active) { s ->
                    if (s.seatIndex == seat) s.copy(peerId = peerId, displayName = displayName) else s
                }
                // Still under the locks, so no other rebuild can copy the old hold onto a newer table.
                rebuilt.setSeatBotTakeover(seat, false)
                Triple(seat, rebuilt, back == null)
            }
        } ?: return false
        sessionCoordinator.broadcastBotTakeover(rebuilt.matchId, seat, botHolding = false)
        publishSeatViews(resendAll = true)
        _uiState.update {
            // A rebuilt table shows by itself; one left as it is still has its AI to take off the Seat.
            if (isNew) it.copy(pendingInviteNotice = "$displayName joined and took Seat ${seat + 1}.") else it.copy(tableTick = it.tableTick + 1)
        }
        refreshSeatConnectionsView()
        notifyWebStateChanged()
        return true
    }

    /**
     * Someone greeted the Hub while a Match is on: they see the table now. Waiting for the next move would
     * leave a returning Player in the lobby for good when that move is theirs.
     */
    private fun showTableToArrival(peerId: String) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        if (!active.isNetworked || active.controller.isSeatViewMirror || !sessionCoordinator.roomState.value.isHost) return
        seatReturningPlayer(peerId, active.controller.matchId)
    }

    /**
     * After any move on a mixed table: apply Connection Switches that reached their Safe Point, and
     * offer a turn code when a turn-code Player is up.
     */
    private fun afterMixedTableChange() {
        val hub = activeMixedHub ?: return
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val now = System.currentTimeMillis()
        // Reading the position and applying the switches it allows are one step for movers.
        withTableMoveLocks {
            val snap = ((_uiState.value.screen as? AppScreen.ActiveTable)?.controller ?: active.controller).snapshot()
            if (snap.dealComplete) {
                handleSeatConnectionEvents(hub.onDealBoundary(now))
            } else {
                for (seat in hub.connections().keys) {
                    if (hub.pendingSwitchFor(seat) == null) continue
                    if (com.cardgames.core.multiplayer.ConnectionSwitchCoordinator.isSafePoint(hub.tempo, seat, snap.activeSeatIndex, false)) {
                        hub.onSafePoint(seat, now)?.let { handleSeatConnectionEvents(listOf(it)) }
                    }
                }
            }
        }
        val controller = (_uiState.value.screen as? AppScreen.ActiveTable)?.controller ?: return
        val turnSeat = mixedTurnCodeSeatOnTurn()
        if (turnSeat != null) {
            val name = controller.seats.firstOrNull { it.seatIndex == turnSeat }?.displayName ?: "Seat ${turnSeat + 1}"
            val summary = if (controller.pendingChoiceSeatIndex() == turnSeat) {
                "Finish your choice: $name"
            } else {
                "Your turn: $name"
            }
            refreshTurnSyncPacket(controller, lastActionSummary = summary, triggerPrompt = true)
        } else if (_uiState.value.pendingTurnSyncPrompt) {
            _uiState.update { it.copy(pendingTurnSyncPrompt = false) }
        }
        refreshSeatConnectionsView()
    }

    /** The turn-code Seat whose turn it is on a mixed table, if any. */
    fun mixedTurnCodeSeatOnTurn(): Int? {
        val hub = activeMixedHub ?: return null
        val controller = (_uiState.value.screen as? AppScreen.ActiveTable)?.controller ?: return null
        val snap = controller.snapshot()
        if (snap.dealComplete) return null
        val seat = snap.activeSeatIndex
        return seat.takeIf { hub.isTurnCodeSeat(it) && it !in controller.botHeldSeats }
    }

    /**
     * A turn-code Player's reply on a mixed table: it must continue this exact Deal, hold only moves
     * for the Seat on turn, and (after the first reply) be signed by the same key as before.
     */
    // A reply's moves, and any switch they bring to its Safe Point, land with other moves held off.
    private fun importMixedTurnReply(packet: MessageTurnCodec.TurnPacket, verified: Boolean): String? =
        withTableMoveLocks { importMixedTurnReplyLocked(packet, verified) }

    private fun importMixedTurnReplyLocked(packet: MessageTurnCodec.TurnPacket, verified: Boolean): String? {
        val hub = activeMixedHub ?: return null
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return null
        val controller = active.controller
        fun reject(reason: String): String? = rejectImport(reason)
        if (!verified) return reject("That turn code's signature doesn't check out.")
        val seat = mixedTurnCodeSeatOnTurn() ?: return reject("No turn-code Player is on turn right now.")
        val name = controller.seats.firstOrNull { it.seatIndex == seat }?.displayName ?: "Seat ${seat + 1}"
        if (hub.isHeldForItsPlayer(seat)) {
            return reject("$name's Seat is kept for its Player. Let someone else take it first, in Seat Connections.")
        }
        val known = hub.ownerOf(seat)
        if (known != null && known != packet.senderPeerId) {
            // A verified reply from a new key: ask, don't refuse outright (a restore makes a new key).
            return askKeyChange(PendingKeyChange(controller.matchId, name, known, packet.senderPeerId, seat, packet, importTargetMode))
        }
        val fresh = packet.actions
        // All or nothing: a bad move part-way through leaves this table as it was.
        val result = SeatViews.applyReply(controller, packet, seat)
        if (result.controller !== controller) {
            _uiState.update { st ->
                val screen = st.screen as? AppScreen.ActiveTable
                if (screen?.controller !== controller) st
                else st.copy(screen = screen.copy(controller = result.controller), tableTick = st.tableTick + 1)
            }
        }
        result.error?.let { return reject(it) }
        highestAcceptedReplySequenceByMatch[controller.matchId] = maxOf(
            highestAcceptedReplySequenceByMatch[controller.matchId] ?: 0,
            packet.turnSequence
        )
        for (entry in fresh) sendSeatMove(controller, seat, entry)
        recordDealReplayIfComplete(controller)
        if (known == null && hub.bindTurnCodeSigner(seat, packet.senderPeerId)) {
            val signerName = BotIdentityCatalog.sanitizeHumanName(packet.senderName.take(24), fallback = name)
            val rebuilt = rebuildMixedSeats(active) { s ->
                if (s.seatIndex == seat) s.copy(peerId = packet.senderPeerId, displayName = signerName) else s
            }
            publishSeatViews(resendAll = true)
        }
        val notice = when {
            result.awaitingChoice -> "$name needs a follow-up choice — send them a new turn code."
            !result.turnCompleted -> "$name still has a move to make — send them a new turn code."
            else -> "Imported $name's turn ✓"
        }
        _uiState.update {
            it.copy(
                selectedCardIds = emptySet(),
                tableTick = it.tableTick + 1,
                pendingTurnSyncPrompt = false,
                pendingInviteNotice = notice
            )
        }
        afterMixedTableChange()
        notifyWebStateChanged()
        return notice
    }

    /**
     * Resolves which [Seat.seatIndex] belongs to the local device for [controller].
     * Ensures guests on seats 1..N view and play their own hand instead of seat 0.
     */
    fun localSeatIndexFor(controller: TableMatchController): Int {
        // A Guest's table is a view of its own Seat.
        if (controller.isSeatViewMirror) return controller.snapshot().viewingSeatIndex.coerceAtLeast(0)
        val mode = _uiState.value.activeSyncMode ?: controller.playMode
        if (mode == PlayMode.PASS_AND_PLAY) {
            return controller.snapshot().viewingSeatIndex
        }
        val myPeerId = _uiState.value.profile.publicKeyHex
        controller.seats.firstOrNull { !it.isAi && it.peerId == myPeerId }?.let { return it.seatIndex }
        val myName = _uiState.value.profile.displayName.trim()
        if (myName.isNotEmpty()) {
            controller.seats.firstOrNull { !it.isAi && it.displayName.equals(myName, ignoreCase = true) }
                ?.let { return it.seatIndex }
        }
        if (mode.isAsyncTurnExchange) {
            val activeSeat = controller.snapshot().activeSeatIndex
            if (controller.seats.firstOrNull { it.seatIndex == activeSeat }?.isAi == false) {
                return activeSeat
            }
        }
        return controller.seats.firstOrNull { !it.isAi }?.seatIndex ?: 0
    }

    /** The table on screen, if people on other devices play at it live and in turns. */
    private fun sharedTable(): TableMatchController? {
        val st = _uiState.value
        val active = st.screen as? AppScreen.ActiveTable ?: return null
        val connections = st.seatConnections?.connections
        val isLive = when {
            connections != null -> connections.values.any { it.cadence == ConnectionCadence.LIVE }
            st.webHostRunning -> true
            else -> active.isNetworked && st.roomState.isActive
        }
        return active.controller.takeIf { isLive && !st.roomState.isSpectator && TurnWatch.hasTurns(it.preset) }
    }

    /** True at a table where a turn can come while the Player looks at something else, until the Match is won. */
    fun isAtSharedTable(): Boolean = sharedTable()?.snapshot()?.isMatchOver == false

    /** True while a shared table waits for a Player on this device. */
    fun tableWaitsForPlayer(): Boolean {
        val controller = sharedTable() ?: return false
        val seatsHere = _uiState.value.seatConnections?.localSeats ?: setOf(localSeatIndexFor(controller))
        return TurnWatch.waitsFor(controller.snapshot(), seatsHere)
    }

    /** True while a shared table waits for a Seat that an AI plays. Only its host's device makes the move. */
    fun isAiOnTurn(): Boolean {
        val snapshot = sharedTable()?.snapshot() ?: return false
        val seat = snapshot.seats.firstOrNull { it.seatIndex == snapshot.activeSeatIndex } ?: return false
        return !snapshot.dealComplete && snapshot.awaitingPrivacyHandoffForSeat == null &&
            (seat.isAi || seat.seatIndex in snapshot.botHeldSeats)
    }

    companion object {
        /** The longest payload [handleIncomingRawPayload] will look at, in characters. */
        const val MAX_INCOMING_PAYLOAD_CHARS = 65_536
        const val MAX_PAUSED_MATCHES = 12
        const val MAX_SAVED_RULESETS = 200
    }

    fun clearTableValidationMessage() {
        _uiState.update { it.copy(tableValidationMessage = null) }
    }

    fun showTableValidationMessage(message: String) {
        _uiState.update { it.copy(tableValidationMessage = message) }
    }

    fun dismissTurnSyncPrompt() {
        _uiState.update { it.copy(pendingTurnSyncPrompt = false) }
    }

    fun toggleCardSelection(card: Card) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val loc = _uiState.value.effectiveLocale.code
        val localSeat = localSeatIndexFor(active.controller)
        val snap = active.controller.snapshot(
            defaultViewerSeat = localSeat,
            localeTag = loc,
            isSpectator = _uiState.value.roomState.isSpectator
        )
        if (!snap.canPlayCardsNow) {
            _uiState.update {
                it.copy(tableValidationMessage = snap.cardPlayDisabledHint ?: GameplayLocalization.hint("cardsCannotPlay", loc))
            }
            return
        }
        _uiState.update { it.copy(selectedCardIds = snap.toggleSelection(it.selectedCardIds, card), tableValidationMessage = null) }
    }

    fun playSelectedCards(): Boolean = withTableMoveLocks { playSelectedCardsLocked() }

    private fun playSelectedCardsLocked(): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        val controller = active.controller
        val loc = _uiState.value.effectiveLocale.code
        controller.localeTag = loc
        val localSeat = localSeatIndexFor(controller)
        val snap = controller.snapshot(
            defaultViewerSeat = localSeat,
            localeTag = loc,
            isSpectator = _uiState.value.roomState.isSpectator
        )
        if (snap.isSpectatorView || refuseWhileHostIsAway(controller)) return false
        val chosen = snap.handCards.filter { it.id in _uiState.value.selectedCardIds }
        val result = controller.playSelectedCardsWithResult(snap.viewingSeatIndex, chosen)
        if (result.accepted) {
            val awaitingPendingChoice = isAwaitingPendingChoice(controller, localSeat, loc)
            if (active.isNetworked && !awaitingPendingChoice) {
                val encoded = "PLAY:${snap.viewingSeatIndex}:${chosen.joinToString(",") { it.id.toString() }}"
                sendSeatMove(controller, snap.viewingSeatIndex, encoded)
            }
            recordDealReplayIfComplete(controller)
            val summary = "${_uiState.value.profile.displayName} played ${chosen.joinToString(" ") { it.displayName }}"
            // Still this Player's turn while they pick between captures or other ways to play the cards.
            val picking = controller.pendingChoiceSeatIndex() == snap.viewingSeatIndex
            onLocalMoveCompleted(controller, summary, promptAsync = !awaitingPendingChoice && !picking)
        } else {
            _uiState.update {
                it.copy(tableValidationMessage = result.reason ?: GameplayLocalization.hint("moveNotLegal", loc))
            }
        }
        return result.accepted
    }

    /** What keeps the table on screen from going on, or null. The table says it until it's over. */
    fun tableTrouble(): TableTrouble? {
        val state = _uiState.value
        val table = (state.screen as? AppScreen.ActiveTable)?.controller ?: return null
        val room = state.roomState
        val onRoom = room.isActive && playsOverRoom(state, table)
        return when {
            onRoom && room.link == RelayLinkState.RETRYING -> TableTrouble.RECONNECTING
            onRoom && room.link == RelayLinkState.LOST && table.isSeatViewMirror -> TableTrouble.LINK_LOST
            onRoom && table.isSeatViewMirror && room.hostIsAway -> TableTrouble.HOST_AWAY
            othersNeedARoom(state, table) -> TableTrouble.NOBODY_CONNECTED
            else -> null
        }
    }

    /**
     * True at a table for Players on other devices that no room or browser page connects, such as an online game that
     * was saved and opened again: nobody can come back until this Player opens one.
     */
    private fun othersNeedARoom(state: AppUiState, table: TableMatchController): Boolean {
        val mode = state.activeSyncMode ?: table.playMode
        val othersCanPlay = when {
            mode == PlayMode.LOCAL_WEB_HOST -> state.webHostRunning
            mode.needsARoom() -> state.roomState.isActive && state.roomState.link != RelayLinkState.LOST
            else -> true
        }
        if (activeMixedHub?.matchId == table.matchId) {
            // Players on this screen and on other connections play on, but nobody gets in by room code.
            return state.roomState.isActive && state.roomState.link == RelayLinkState.LOST
        }
        if (othersCanPlay) return false
        val snapshot = table.snapshot()
        return !snapshot.isMatchOver &&
            table.seats.any { !it.isAi && it.peerId != state.profile.publicKeyHex && it.seatIndex !in snapshot.botHeldSeats }
    }

    /** False for a table that came by turn code, say, while a room from before is still open. */
    private fun playsOverRoom(state: AppUiState, table: TableMatchController): Boolean =
        (state.activeSyncMode ?: table.playMode).needsARoom() || activeMixedHub?.matchId == table.matchId

    private fun PlayMode.needsARoom(): Boolean = when (this) {
        PlayMode.WEBRTC_P2P, PlayMode.LAN_TCP_P2P, PlayMode.NEARBY_P2P, PlayMode.BLUETOOTH_P2P, PlayMode.USB_DIRECT_P2P -> true
        else -> false
    }

    /** A Guest's move goes to the Hub. While the Hub can't be reached, say so instead of losing the move. */
    private fun refuseWhileHostIsAway(controller: TableMatchController): Boolean {
        if (!controller.isSeatViewMirror || !sessionCoordinator.roomState.value.hostIsAway) return false
        if (!playsOverRoom(_uiState.value, controller)) return false
        _uiState.update { it.copy(tableValidationMessage = "Reconnecting to the host…") }
        return true
    }

    private fun isAwaitingPendingChoice(controller: TableMatchController, seatIndex: Int, loc: String): Boolean =
        controller.snapshot(defaultViewerSeat = seatIndex, localeTag = loc).actionButtons.any {
            it.id.startsWith("WILD_SUIT:") ||
                it.id.startsWith("SWAP_SEAT:") ||
                it.id.startsWith("FISHING_CAPTURE:") ||
                it.id.startsWith("NN_VALUE:")
        }

    fun triggerTableAction(actionId: String): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        val localSeat = localSeatIndexFor(active.controller)
        return triggerSeatAction(localSeat, actionId)
    }

    fun triggerSeatAction(seatIndex: Int, actionId: String): Boolean = withTableMoveLocks { triggerSeatActionLocked(seatIndex, actionId) }

    private fun triggerSeatActionLocked(seatIndex: Int, actionId: String): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        val controller = active.controller
        if (refuseWhileHostIsAway(controller)) return false
        // A Guest asks for the next Deal; the Hub shuffles it.
        val effectiveActionId = if (actionId == "NEXT_DEAL" && !controller.isSeatViewMirror &&
            (active.isNetworked || (_uiState.value.activeSyncMode?.isMultiDevice == true))
        ) {
            "NEXT_DEAL:${nextNonZeroSeed()}"
        } else {
            actionId
        }
        val ok = controller.triggerAction(seatIndex, effectiveActionId)
        if (ok) {
            val isChoiceControlAction = effectiveActionId == "FISHING_CAPTURE_CANCEL" ||
                effectiveActionId.startsWith("FISHING_CAPTURE_CANCEL:") ||
                effectiveActionId.startsWith("FISHING_CAPTURE_PAGE:") ||
                effectiveActionId == "NN_VALUE_CANCEL" ||
                effectiveActionId.startsWith("NN_VALUE_CANCEL:")
            val isLocalChoiceControl = !controller.isSeatViewMirror && isChoiceControlAction
            if (active.isNetworked && !isLocalChoiceControl) {
                val encoded = "ACT:$seatIndex:$effectiveActionId"
                sendSeatMove(controller, seatIndex, encoded)
            }
            recordDealReplayIfComplete(controller)
            val label = if (effectiveActionId.startsWith("NEXT_DEAL")) "Started Deal #${controller.dealNumber}" else "${_uiState.value.profile.displayName} made a move"
            onLocalMoveCompleted(controller, label, promptAsync = !isLocalChoiceControl)
        } else if (!controller.isSeatViewMirror) {
            // A Guest's second press only waits for the host's answer to the first.
            _uiState.update { it.copy(tableValidationMessage = GameplayLocalization.hint("moveNotLegal", it.effectiveLocale.code)) }
        }
        return ok
    }

    fun playSeatCards(seatIndex: Int, cards: List<Card>): Boolean = withTableMoveLocks { playSeatCardsLocked(seatIndex, cards) }

    private fun playSeatCardsLocked(seatIndex: Int, cards: List<Card>): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        val controller = active.controller
        val loc = _uiState.value.effectiveLocale.code
        controller.localeTag = loc
        if (refuseWhileHostIsAway(controller)) return false
        val result = controller.playSelectedCardsWithResult(seatIndex, cards)
        if (result.accepted) {
            val awaitingPendingChoice = isAwaitingPendingChoice(controller, seatIndex, loc)
            if (active.isNetworked && !awaitingPendingChoice) {
                sendSeatMove(controller, seatIndex, "PLAY:$seatIndex:${cards.joinToString(",") { it.id.toString() }}")
            }
            recordDealReplayIfComplete(controller)
            onLocalMoveCompleted(controller, "${_uiState.value.profile.displayName} played ${cards.joinToString(" ") { it.displayName }}", promptAsync = !awaitingPendingChoice)
        } else {
            _uiState.update {
                it.copy(tableValidationMessage = result.reason ?: GameplayLocalization.hint("cardCannotPlay", loc))
            }
        }
        return result.accepted
    }

    fun stepAiTurnIfNeeded(): Boolean = withTableMoveLocks { stepAiTurnIfNeededLocked() }

    private fun stepAiTurnIfNeededLocked(): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        val controller = active.controller
        if (active.isNetworked) {
            val activeSeatIdx = controller.snapshot().activeSeatIndex
            val seat = controller.seats.firstOrNull { it.seatIndex == activeSeatIdx }
            // The Hub runs every Bot: Guests' tables only show the Hub's Seat Views.
            val room = sessionCoordinator.roomState.value
            if (seat == null || (room.isActive && !room.isHost)) return false
        }
        val beforeCount = controller.currentActionCount()
        val ok = controller.stepAiTurnIfNeeded()
        if (ok) {
            if (active.isNetworked) {
                val history = controller.currentActionHistory()
                for (i in beforeCount until history.size) {
                    val entry = history[i]
                    val seatIdx = entry.split(":").getOrNull(1)?.toIntOrNull() ?: 0
                    sendSeatMove(controller, seatIdx, entry)
                }
            }
            recordDealReplayIfComplete(controller)
            _uiState.update { it.copy(tableTick = it.tableTick + 1) }
            afterMixedTableChange()
            // On a turn-code table, a Bot's move can hand the turn to a Player on another device.
            if (activeMixedHub == null && (_uiState.value.activeSyncMode ?: controller.playMode).isAsyncTurnExchange) {
                refreshTurnSyncPacket(controller, lastActionSummary = "Your turn", triggerPrompt = true)
            }
            notifyWebStateChanged()
        }
        return ok
    }

    private fun onLocalMoveCompleted(controller: TableMatchController, summary: String, promptAsync: Boolean) {
        val syncMode = _uiState.value.activeSyncMode ?: controller.playMode
        _uiState.update {
            it.copy(
                selectedCardIds = emptySet(),
                // The host may have answered already, and not taken the move.
                tableValidationMessage = it.tableValidationMessage?.takeIf { controller.moveRefused },
                soloHintAsked = false,
                tableTick = it.tableTick + 1
            )
        }
        if (activeMixedHub != null) {
            afterMixedTableChange()
        } else if (syncMode.isAsyncTurnExchange) {
            refreshTurnSyncPacket(controller, lastActionSummary = summary, triggerPrompt = promptAsync)
        }
        notifyWebStateChanged()
    }

    private fun nextNonZeroSeed(): Long {
        var s = seedRng.nextLong()
        while (s == 0L) s = seedRng.nextLong()
        return s
    }

    fun undoLastMove(): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        val ok = active.controller.undoLastHumanMove()
        if (ok) {
            _uiState.update { it.copy(selectedCardIds = emptySet(), tableValidationMessage = null, soloHintAsked = false, tableTick = it.tableTick + 1) }
        }
        return ok
    }

    fun setPreferredSkin(skin: RegionalSuitSkin) {
        val updated = _uiState.value.uiPrefs.copy(preferredSkin = skin)
        repository.saveUiPreferences(updated)
        _uiState.update { it.copy(uiPrefs = updated) }
    }

    fun setSortHandByRank(byRank: Boolean) {
        val updated = _uiState.value.uiPrefs.copy(sortHandByRank = byRank)
        repository.saveUiPreferences(updated)
        _uiState.update { it.copy(uiPrefs = updated) }
    }

    fun setAiPaceMs(paceMs: Long) {
        val updated = _uiState.value.uiPrefs.copy(aiPaceMs = paceMs.coerceIn(80L, 1500L))
        repository.saveUiPreferences(updated)
        _uiState.update { it.copy(uiPrefs = updated) }
    }

    fun setFeltTheme(theme: TableFeltTheme) {
        val updated = _uiState.value.uiPrefs.copy(feltTheme = theme)
        repository.saveUiPreferences(updated)
        _uiState.update { it.copy(uiPrefs = updated) }
    }

    fun setCardBackPattern(pattern: CardBackPattern) {
        val updated = _uiState.value.uiPrefs.copy(cardBackPattern = pattern)
        repository.saveUiPreferences(updated)
        _uiState.update { it.copy(uiPrefs = updated) }
    }

    fun setDefaultAiTier(tier: Int) {
        val clamped = tier.coerceIn(1, 10)
        val updated = _uiState.value.uiPrefs.copy(defaultAiTier = clamped)
        repository.saveUiPreferences(updated)
        _uiState.update { it.copy(uiPrefs = updated) }
    }

    /**
     * True where one Seat is this device's own, so that an AI can hold it while its Player is away. Players who
     * share the screen have a Seat each, and a turn code's guest only has the host's picture of the table.
     */
    fun canLeaveSeatToAi(): Boolean {
        val state = _uiState.value
        val table = (state.screen as? AppScreen.ActiveTable)?.controller ?: return false
        val humans = table.seats.filter { !it.isAi }
        val mode = state.activeSyncMode ?: table.playMode
        return when {
            table.isSeatViewMirror -> humans.any { it.peerId == state.profile.publicKeyHex }
            state.seatConnections != null -> state.seatConnections.localSeats.size == 1
            mode == PlayMode.PASS_AND_PLAY || mode == PlayMode.SPLIT_TABLE -> humans.size == 1
            else -> true
        }
    }

    private fun ownSeatIsWithAi(): Boolean {
        val controller = (_uiState.value.screen as? AppScreen.ActiveTable)?.controller ?: return false
        return localSeatIndexFor(controller) in controller.botHeldSeats
    }

    /** Lets an AI play this device's own Seat, or takes it back (Issues #54, #59). */
    fun toggleAfkBotTakeover() {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        if (!canLeaveSeatToAi()) return
        val controller = active.controller
        if (refuseWhileHostIsAway(controller)) return
        val localSeat = localSeatIndexFor(controller)
        val nowHolding = localSeat !in controller.botHeldSeats
        // A Guest's table shows it once the Hub has done it.
        if (!controller.isSeatViewMirror) sessionCoordinator.withTakeoverLock { controller.setSeatBotTakeover(localSeat, nowHolding) }
        if (active.isNetworked) {
            sessionCoordinator.leaveSeatToAi(controller.matchId, localSeat, nowHolding)
            syncRoomState()
        }
        _uiState.update { it.copy(tableTick = it.tableTick + 1) }
    }

    /** Triggers safe auto-play when the turn countdown timer reaches 0 (Issue #54). */
    /**
     * Plays a timed-out turn. [expectedSeat], [expectedDeal] and [expectedActionCount] are what the
     * timer started on: if the table has moved on since (another Seat's turn), the expiry is stale.
     */
    fun triggerTurnTimeoutAutoPlay(expectedSeat: Int? = null, expectedDeal: Int? = null, expectedActionCount: Int? = null): Boolean =
        withTableMoveLocks { triggerTurnTimeoutAutoPlayLocked(expectedSeat, expectedDeal, expectedActionCount) }

    private fun triggerTurnTimeoutAutoPlayLocked(expectedSeat: Int?, expectedDeal: Int?, expectedActionCount: Int?): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        val controller = active.controller
        val seatIdx = controller.snapshot().activeSeatIndex
        if (expectedSeat != null && seatIdx != expectedSeat) return false
        if (expectedDeal != null && controller.dealNumber != expectedDeal) return false
        if (expectedActionCount != null && controller.currentActionCount() != expectedActionCount) return false
        val mixed = activeMixedHub
        // A turn-code Player plays on their own schedule, so the Turn Timer never runs for them.
        if (mixed?.isTurnCodeSeat(seatIdx) == true) return false
        if (mixed != null && seatIdx in mixed.awaitingSeats() && seatIdx !in controller.botHeldSeats) return false
        // A Player in their reconnect grace keeps their turn; only the takeover after grace plays it.
        val ownerPeer = controller.seats.firstOrNull { it.seatIndex == seatIdx }?.peerId
        if (seatIdx !in controller.botHeldSeats && ownerPeer != null &&
            ownerPeer in sessionCoordinator.roomState.value.disconnectedPeerIds
        ) return false
        val hubRunsSeat = mixed != null && sessionCoordinator.roomState.value.isHost && seatIdx in mixed.localSeats()
        if (!hubRunsSeat && active.isNetworked && sessionCoordinator.roomState.value.isActive) {
            val seat = controller.seats.firstOrNull { it.seatIndex == seatIdx }
            // The Hub plays every timed-out turn; a Guest's table can't move by itself.
            if (seat == null || !sessionCoordinator.roomState.value.isHost) return false
        }
        val beforeCount = controller.currentActionCount()
        val ok = controller.autoPlayForTimeout(seatIdx)
        if (ok) {
            if (active.isNetworked) {
                val history = controller.currentActionHistory()
                for (i in beforeCount until history.size) {
                    val entry = history[i]
                    val entrySeat = entry.split(":").getOrNull(1)?.toIntOrNull() ?: seatIdx
                    sendSeatMove(controller, entrySeat, entry)
                }
            }
            recordDealReplayIfComplete(controller)
            _uiState.update { it.copy(selectedCardIds = emptySet(), tableTick = it.tableTick + 1) }
            afterMixedTableChange()
            notifyWebStateChanged()
        }
        return ok
    }

    /** Escalates Poker blinds by 2× when the blind-escalation interval elapses (Issue #54). */
    fun escalateBlindsIfDue(): Long? {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return null
        val newBet = withTableMoveLocks { active.controller.escalateBlinds() }
        if (newBet != null) {
            _uiState.update { it.copy(tableTick = it.tableTick + 1) }
            publishSeatViews()
        }
        return newBet
    }

    /** Shows a hint in Solo AI matches (Issue #58). It follows the table until the Player moves or closes it. */
    fun requestSoloCoachHint() {
        if (_uiState.value.screen is AppScreen.ActiveTable) _uiState.update { it.copy(soloHintAsked = true) }
    }

    fun dismissSoloCoachHint() {
        _uiState.update { it.copy(soloHintAsked = false) }
    }

    /** Interactive Pre-Game Lobby: toggles ready check for the local peer (Issue #60). */
    fun toggleLobbyReady(claimedSeatIndex: Int = -1) {
        val cur = sessionCoordinator.roomState.value
        val nowReady = sessionCoordinator.localPeerId !in cur.readyPeers
        sessionCoordinator.setLocalReady(ready = nowReady, claimedSeatIndex = claimedSeatIndex)
        syncRoomState()
    }

    /** Interactive Pre-Game Lobby: claims a preferred human seat index (Issue #60). */
    fun claimLobbySeat(seatIndex: Int) {
        val cur = sessionCoordinator.roomState.value
        val alreadyReady = sessionCoordinator.localPeerId in cur.readyPeers
        sessionCoordinator.setLocalReady(ready = alreadyReady, claimedSeatIndex = seatIndex)
        syncRoomState()
    }

    /** Host broadcasts live preset/ruleset updates to lobby guests (Issues #58, #60). */
    fun broadcastLobbyPreview(presetId: String, ruleset: Ruleset, seatCount: Int) {
        activeLobbySeatCount = seatCount
        sessionCoordinator.broadcastRulesPreview(presetId, ruleset, seatCount)
        syncRoomState()
        notifyWebStateChanged()
    }

    /** Proposes a between-deal Drop-In house-rule change (Issue #55). */
    fun proposeBetweenDealRule(key: String, value: String) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        if (active.isNetworked) {
            sessionCoordinator.proposeHouseRule(key, value)
            syncRoomState()
        } else {
            active.controller.applyHouseRuleForNextDeal(key, value)
            _uiState.update { it.copy(tableTick = it.tableTick + 1) }
        }
        notifyWebStateChanged()
    }

    /** Votes on an active Drop-In between-deal house-rule proposal (Issue #55). */
    fun voteBetweenDealRule(proposalId: String, approve: Boolean) {
        sessionCoordinator.voteHouseRule(proposalId, approve)
        syncRoomState()
    }

    /** Requests deterministic state resync from the host after reconnecting mid-game (Issue #59). */
    fun requestMidGameResync() {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        sessionCoordinator.requestResync(active.controller.matchId)
        syncRoomState()
    }

    /** The Match whose end is in the statistics already, so that leaving its table doesn't count it again. */
    private var countedMatchId: String? = null

    /** Counts [controller]'s Match as soon as it has a winner, because the next one can start at the same table. */
    private fun countFinishedMatch(controller: TableMatchController) {
        if (controller.snapshot().isMatchOver) {
            runCatching { recordLocalMatchOutcomeIfEligible(controller) }
                .onFailure { reportStorageFailure("Couldn't save the statistics", it) }
        } else if (countedMatchId == controller.matchId) {
            countedMatchId = null
        }
    }

    private fun recordLocalMatchOutcomeIfEligible(controller: TableMatchController) {
        if (_uiState.value.roomState.isSpectator) return
        if (controller.snapshot().isMatchOver) {
            if (countedMatchId == controller.matchId) return
            countedMatchId = controller.matchId
        }
        LocalMatchOutcome.of(controller, _uiState.value.profile.publicKeyHex)?.let(repository::recordMatchOutcome)
    }

    /** Post-match 'Switch Game (Keep Room)' flow: returns host & peers to Lobby with new preset while keeping P2P room open (Issue #58). */
    fun switchGameKeepingRoom(preset: PresetMetadata, ruleset: Ruleset = preset.defaultRuleset) {
        val room = sessionCoordinator.roomState.value
        // A guest leaving through Keep Room would abandon the shared table while everyone else stays in it.
        if (room.isActive && !room.isHost) return
        val active = _uiState.value.screen as? AppScreen.ActiveTable
        if (active != null) {
            recordLocalMatchOutcomeIfEligible(active.controller)
            keepReplacedTable()
        }
        val playMode = if (room.isActive) {
            playModeFor(room.transportKind)
        } else {
            active?.controller?.playMode ?: PlayMode.SOLO_AI
        }
        if (room.isActive && room.isHost) {
            // Back in the lobby, nobody holds a Seat: a Player may rejoin on any connection before the next Match.
            (sessionCoordinator.activeTransport() as? CompositePeerTransport)?.clearPins()
            val seatCount = (preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers)
                .coerceAtLeast(room.connectedPeers.size.coerceIn(preset.minPlayers, preset.maxPlayers))
            sessionCoordinator.broadcastRulesPreview(preset.id, ruleset, seatCount)
        }
        _uiState.update {
            it.copy(
                stats = repository.loadStats(),
                screen = AppScreen.Lobby(preset = preset, ruleset = ruleset, initialPlayMode = playMode),
                activeSyncMode = null,
                seatConnections = null,
                roomState = sessionCoordinator.roomState.value,
                selectedCardIds = emptySet(),
                soloHintAsked = false,
                tableValidationMessage = null
            )
        }
        notifyWebStateChanged()
    }

    fun confirmPassAndPlayHandoff() {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        active.controller.confirmPassAndPlayHandoff()
        _uiState.update { it.copy(selectedCardIds = emptySet(), tableValidationMessage = null, tableTick = it.tableTick + 1) }
    }

    /** Calls out to everyone at the table, as the Player whose hand this screen shows. */
    fun emitCallout(callout: QuickCallout) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val controller = active.controller
        if (controller.isSeatViewMirror && controller.snapshot().isSpectatorView) return
        val said = TableMessage.Callout(controller.matchId, localSeatIndexFor(controller), callout)
        if (showCallout(said, TableCallouts.OWN_GAP_MS) && active.isNetworked) sessionCoordinator.sendCallout(said)
    }

    /** Shows [said] at the table on screen, here and in this device's browser guests. False if it was ignored. */
    private fun showCallout(said: TableMessage.Callout, gapMs: Long): Boolean {
        var shown = false
        _uiState.update { st ->
            val table = (st.screen as? AppScreen.ActiveTable)?.controller
            val next = if (table?.matchId != said.matchId || table.seats.none { it.seatIndex == said.seatIndex }) null
            else st.callouts.plus(said.matchId, said.seatIndex, said.callout, System.currentTimeMillis(), gapMs)
            shown = next != null
            if (next == null) st else st.copy(callouts = next)
        }
        if (shown) localWebHostServer?.notifyStateChanged()
        return shown
    }

    /** The Hub limits how often each Player is heard; a Guest shows whatever the Hub passes on. */
    private fun handleIncomingCallout(said: TableMessage.Callout): Boolean =
        showCallout(said, if (sessionCoordinator.roomState.value.isHost) TableCallouts.HUB_GAP_MS else 0)

    fun deletePausedMatch(matchId: String) {
        // An archive that turned unreadable is left alone: keep the list on screen and say why.
        runCatching {
            repository.removePausedMatch(matchId)
            repository.loadPausedMatches()
        }.onSuccess { list -> _uiState.update { it.copy(pausedMatches = list) } }
            .onFailure { reportStorageFailure("Couldn't remove the paused match", it) }
    }

    /**
     * Back or the exit button at a table: leaves a table of this device's own at once (it is saved),
     * but asks first when other people are at it, because one Back gesture would drop them or this Player.
     */
    fun requestLeaveTable() {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val prompt = leavePromptFor(active)
        if (prompt == null) pauseAndExitTable() else _uiState.update { it.copy(leavePrompt = prompt) }
    }

    fun confirmLeaveTable() {
        val prompt = _uiState.value.leavePrompt ?: return
        _uiState.update { it.copy(leavePrompt = null) }
        // Another table may have opened while the question was on screen.
        if ((_uiState.value.screen as? AppScreen.ActiveTable)?.controller?.matchId == prompt.matchId) pauseAndExitTable()
    }

    fun dismissLeavePrompt() {
        _uiState.update { it.copy(leavePrompt = null) }
    }

    /** What to ask before leaving [active]; null when nobody else is at it, or this device only watches. */
    private fun leavePromptFor(active: AppScreen.ActiveTable): LeavePrompt? {
        val controller = active.controller
        val st = _uiState.value
        if (controller.isSeatViewMirror) {
            if (controller.snapshot().isSpectatorView) return null
            val means = if (active.isNetworked) LeavingMeans.OTHERS_PLAY_ON else LeavingMeans.WAIT_FOR_TURN_CODE
            return LeavePrompt(controller.matchId, means)
        }
        if (activeMixedHub != null) return LeavePrompt(controller.matchId, LeavingMeans.CLOSES_UNSAVED)
        val room = sessionCoordinator.roomState.value
        val inRoom = if (active.isNetworked && room.isActive) {
            (room.connectedPeers.keys - st.profile.publicKeyHex - room.disconnectedPeerIds).size
        } else {
            0
        }
        val inBrowsers = if (st.webHostRunning) st.webHostPlayers.size else 0
        val others = inRoom + inBrowsers
        if (others == 0) return null
        val means = if (controller.snapshot().isMatchOver) LeavingMeans.CLOSES_FINISHED else LeavingMeans.CLOSES_AND_SAVES
        return LeavePrompt(controller.matchId, means, others)
    }

    fun pauseAndExitTable() {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val controller = active.controller
        if (controller.isSeatViewMirror || activeMixedHub != null) {
            // A Guest has no deal to save; they rejoin the Hub's table with the same invite. A per-player
            // table isn't saved either: a saved match keeps no Seat Connections, so Resume would put every
            // remote Player on this screen.
            finishExitingActiveTable(active)
            return
        }
        if (forgetFinishedMatch(controller)) {
            finishExitingActiveTable(active)
            return
        }
        val snapshot = controller.exportPausedSnapshot()
        val existing = repository.loadPausedMatches()
        val alreadySaved = existing.any { it.matchId == snapshot.matchId }
        if (!alreadySaved && existing.size >= MAX_PAUSED_MATCHES) {
            // Warn player before evicting any unfinished saved match
            _uiState.update { it.copy(pendingPauseEviction = snapshot) }
            return
        }
        val saved = runCatching { repository.savePausedMatch(snapshot) }
        if (saved.isFailure) {
            val err = saved.exceptionOrNull()?.message ?: "Match history is too large to pause safely."
            _uiState.update { it.copy(tableValidationMessage = "Could not save paused match: $err") }
            return
        }
        finishExitingActiveTable(active)
    }

    /**
     * True when [controller]'s Match has a winner, so there is nothing to go on with later. A copy saved
     * while it was being played is dropped: it would offer the finished game under Continue Playing.
     */
    private fun forgetFinishedMatch(controller: TableMatchController): Boolean {
        if (!controller.snapshot().isMatchOver) return false
        if (repository.loadPausedMatches().any { it.matchId == controller.matchId }) deletePausedMatch(controller.matchId)
        return true
    }

    /**
     * Quietly persists the active match when the app moves to the background (e.g. Activity onStop),
     * ensuring 1-human Solo and multiplayer tables can always be resumed even if the OS stops the app.
     */
    fun autoSaveActiveMatchIfNeeded() {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        // Neither a Guest's mirror nor a per-player table can be resumed from a saved match (see pauseAndExitTable).
        if (active.controller.isSeatViewMirror || activeMixedHub != null) return
        if (forgetFinishedMatch(active.controller)) return
        val snapshot = active.controller.exportPausedSnapshot()
        val existing = repository.loadPausedMatches()
        val alreadySaved = existing.any { it.matchId == snapshot.matchId }
        if (alreadySaved || existing.size < MAX_PAUSED_MATCHES) {
            if (runCatching { repository.savePausedMatch(snapshot) }.isSuccess) {
                _uiState.update { it.copy(pausedMatches = repository.loadPausedMatches()) }
            }
        }
    }

    /**
     * Saves the game on screen before something else takes its place (another game, a room this device
     * joined, a turn code), so it can be resumed from Home. Goes past [MAX_PAUSED_MATCHES] into the
     * archive's spare room, because there is no moment to ask which saved game to drop.
     * [nextMatchId] is the table about to be shown; the same Match isn't being replaced.
     */
    private fun keepReplacedTable(nextMatchId: String? = null) {
        val controller = (_uiState.value.screen as? AppScreen.ActiveTable)?.controller ?: return
        if (controller.matchId == nextMatchId || controller.isSeatViewMirror || activeMixedHub != null) return
        if (forgetFinishedMatch(controller)) return
        runCatching {
            val saved = repository.loadPausedMatches()
            check(saved.size < LocalPersistenceRepository.MAX_PAUSED_MATCHES_STORED || saved.any { it.matchId == controller.matchId }) {
                "there are ${saved.size} saved games already. Delete one to make room."
            }
            repository.savePausedMatch(controller.exportPausedSnapshot())
            repository.loadPausedMatches()
        }.onSuccess { list -> _uiState.update { it.copy(pausedMatches = list) } }
            .onFailure { reportStorageFailure("The game that was open wasn't saved", it) }
    }

    fun confirmPauseWithEviction(evictMatchId: String?) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val pending = _uiState.value.pendingPauseEviction
        if (pending != null && evictMatchId != null) {
            // Save the table as it is now (moves may have arrived while the dialog was open), and only if
            // the dialog still belongs to this table.
            val current = active.controller.exportPausedSnapshot()
            if (current.matchId != pending.matchId) {
                _uiState.update { it.copy(pendingPauseEviction = null) }
                return
            }
            // One write replaces the evicted match with this table; on failure the old archive is kept.
            val saved = runCatching { repository.replacePausedMatch(evictMatchId, current) }
            if (saved.isFailure) {
                val err = saved.exceptionOrNull()?.message ?: "Match history is too large to pause safely."
                _uiState.update {
                    it.copy(
                        pendingPauseEviction = null,
                        tableValidationMessage = "Could not save paused match: $err"
                    )
                }
                return
            }
        } else if (evictMatchId != null) {
            repository.removePausedMatch(evictMatchId)
        }
        _uiState.update { it.copy(pendingPauseEviction = null) }
        finishExitingActiveTable(active)
    }

    fun cancelPauseEviction() {
        _uiState.update { it.copy(pendingPauseEviction = null) }
    }

    private fun finishExitingActiveTable(active: AppScreen.ActiveTable) {
        val controller = active.controller
        recordLocalMatchOutcomeIfEligible(controller)
        val leftTable = leftTableFor(active)
        if (active.isNetworked) {
            leaveP2pRoom()
        }
        if (localWebHostServer != null || _uiState.value.webHostRunning || browserTokenToSeat.isNotEmpty()) {
            stopLocalWebHost()
        }
        _uiState.update {
            it.copy(
                pausedMatches = repository.loadPausedMatches(),
                stats = repository.loadStats(),
                screen = AppScreen.Home,
                leftTable = leftTable,
                activeSyncMode = null,
                seatConnections = null,
                selectedCardIds = emptySet(),
                callouts = TableCallouts(),
                tableValidationMessage = null,
                leavePrompt = null,
                pendingPauseEviction = null
            )
        }
    }

    /**
     * The table to offer a way back to after leaving [active]: someone else's, reached with a room
     * code. The same-room channels find their table in the Lobbies tab instead, and a Host's own
     * table is saved to resume.
     */
    private fun leftTableFor(active: AppScreen.ActiveTable): LeftTable? {
        val room = sessionCoordinator.roomState.value
        if (!active.controller.isSeatViewMirror || !room.isActive || room.isHost) return null
        if (room.transportKind != TransportChannelKind.INTERNET_WEBRTC || room.roomCode.length != 6) return null
        return LeftTable(room.roomCode, active.controller.preset.id, room.isSpectator)
    }

    // --- Join Dialog & Deep-Link / QR Invites (Issue #16) ---

    fun openJoinDialog() {
        _uiState.update { it.copy(showJoinDialog = true, joinError = null) }
    }

    /** The host's address, when this device joined by one instead of a room code. */
    @Volatile private var joinedAddress: Pair<TransportChannelKind, String>? = null

    /** The join form filled in for the room this table lost, so that one press tries it again. */
    fun openJoinDialogForLostRoom() {
        val room = sessionCoordinator.roomState.value
        updateJoinInput(joinedAddress?.takeIf { it.first == room.transportKind }?.second ?: room.roomCode)
        selectJoinTransport(room.transportKind)
        setJoinAsSpectator(room.isSpectator)
        openJoinDialog()
    }

    /** Shows the join form with what was entered and why it failed, when the problem would otherwise go unseen. */
    fun showJoinProblem() {
        _uiState.update {
            val lobbiesFormOnScreen = it.screen == AppScreen.Home && it.activeTab == HomeTab.LOBBIES
            val alreadyTold = it.joinError == null || lobbiesFormOnScreen || it.pendingInviteNotice != null
            if (alreadyTold) it else it.copy(showJoinDialog = true)
        }
    }

    /** Closes the join form; a join still connecting is called off, so it can't open a table later. */
    fun dismissJoinDialog() {
        cancelJoin()
        _uiState.update {
            // The form already showed why the join failed, so don't repeat it as a notice.
            val notice = it.pendingInviteNotice.takeIf { _ -> it.joinError == null }
            it.copy(showJoinDialog = false, joinError = null, pendingInviteNotice = notice)
        }
    }

    /** Stops waiting for the join in progress, if any, and keeps what was entered. */
    fun cancelJoin() {
        if (_uiState.value.joiningAttempt == null) return
        // At a table, its own connection stays; from Home there is nothing else to keep.
        if (_uiState.value.screen is AppScreen.ActiveTable) cancelPendingJoin() else leaveP2pRoom()
        _uiState.update { it.copy(pendingInviteNotice = null) }
    }

    fun updateJoinInput(value: String) {
        _uiState.update { it.copy(joinInput = value, joinError = null) }
    }

    fun selectJoinTransport(kind: TransportChannelKind) {
        _uiState.update { it.copy(joinTransportKind = kind, joinError = null) }
    }

    fun setJoinAsSpectator(asSpectator: Boolean) {
        _uiState.update { it.copy(joinAsSpectator = asSpectator, joinError = null) }
    }

    fun submitJoinDialog(): Boolean {
        val raw = _uiState.value.joinInput.trim()
        val loc = _uiState.value.effectiveLocale.code
        val asSpectator = _uiState.value.joinAsSpectator
        val attemptBefore = latestJoinAttempt()

        // 1. Universal turn code / join invite / deep link / IP:port intake
        if (MessageTurnCodec.extractCode(raw) != null ||
            JoinInviteCodec.extractCode(raw) != null ||
            InviteLinkCodec.roomCodeFromWebLink(raw) != null ||
            raw.startsWith("${InviteLinkCodec.SCHEME}://", ignoreCase = true)
        ) {
            val handled = handleIncomingRawPayload(raw, asSpectator = asSpectator) != null
            if (handled) {
                settleJoinForm(attemptBefore)
            } else {
                val err = sessionCoordinator.roomState.value.lastError
                    ?: _uiState.value.pendingInviteNotice
                    ?: GameplayLocalization.ui("invalidInviteError", loc)
                _uiState.update { it.copy(joinError = err) }
            }
            return handled
        }

        // 2. Direct IP[:port] for USB Direct or Same Wi-Fi LAN
        val selectedKind = _uiState.value.joinTransportKind
        if (selectedKind == TransportChannelKind.USB_DIRECT || selectedKind == TransportChannelKind.LOCAL_LAN) {
            val ipPortMatch = Regex("""^([0-9]{1,3}(?:\.[0-9]{1,3}){3})(?::([0-9]{2,5}))?$""").matchEntire(raw)
            if (ipPortMatch != null) {
                val hostIp = ipPortMatch.groupValues[1]
                val port = ipPortMatch.groupValues[2].toIntOrNull()
                    ?: if (selectedKind == TransportChannelKind.USB_DIRECT) UsbDirectTransport.DEFAULT_USB_TCP_PORT else 0
                if (selectedKind == TransportChannelKind.USB_DIRECT && port in 1..65535) {
                    val ok = joinUsbDirectHost(hostIp, port, asSpectator = asSpectator)
                    if (ok) {
                        settleJoinForm(attemptBefore)
                    } else {
                        _uiState.update {
                            it.copy(joinError = sessionCoordinator.roomState.value.lastError ?: it.pendingInviteNotice ?: "Unable to connect via USB")
                        }
                    }
                    return ok
                } else if (port in 1..65535) {
                    val ok = joinLanDirectHost(hostIp, port, asSpectator = asSpectator)
                    if (ok) {
                        settleJoinForm(attemptBefore)
                    } else {
                        _uiState.update {
                            it.copy(joinError = sessionCoordinator.roomState.value.lastError ?: it.pendingInviteNotice ?: "Unable to connect to LAN host")
                        }
                    }
                    return ok
                }
            }
        }

        // 3. Standard 6-character room code
        val cleanCode = raw.uppercase().filter { it.isLetterOrDigit() }
        if (cleanCode.length != 6) {
            _uiState.update { it.copy(joinError = AppStringsCatalog.forLocale(loc).joinPrompt) }
            return false
        }
        val ok = joinRoomByPayload(
            payload = InviteLinkPayload(roomCode = cleanCode),
            transportKind = selectedKind,
            asSpectator = asSpectator
        )
        if (ok) {
            settleJoinForm(attemptBefore)
        } else {
            val err = sessionCoordinator.roomState.value.lastError
                ?: _uiState.value.pendingInviteNotice
                ?: GameplayLocalization.ui("invalidInviteError", loc)
            _uiState.update { it.copy(joinError = err) }
        }
        return ok
    }

    fun handleIncomingInviteUri(uri: String, asSpectator: Boolean = false): Boolean {
        return handleIncomingRawPayload(uri, asSpectator = asSpectator) != null
    }

    /**
     * Universal payload router for QR scans, NFC taps, ultrasonic acoustic packets, deep links
     * (`mcg://join?...`, `mcg://turn?...`), Android `ACTION_SEND` shared text, or pasted codes.
     * Returns a user-facing status notice if handled, or null if unrecognized.
     */
    fun handleIncomingRawPayload(
        raw: String,
        viaUltrasonic: Boolean = false,
        asSpectator: Boolean = false
    ): String? {
        if (raw.length > MAX_INCOMING_PAYLOAD_CHARS) return null
        val text = raw.trim()
        if (text.isEmpty()) return null

        // 1. Async Turn Sync packet (`MCGT3:...` or `mcg://turn?data=MCGT3:...`)
        if (MessageTurnCodec.extractCode(text) != null) {
            val targetMode = if (viaUltrasonic) PlayMode.ULTRASONIC_AUDIO else PlayMode.SMS_MMS_RCS
            return importTurnCode(text, targetMode = targetMode)
        }

        // 2. Universal multi-channel Join Invite (`MCGJ2:...` or `mcg://join?data=MCGJ2:...`)
        if (JoinInviteCodec.extractCode(text) != null) {
            val invite = runCatching { JoinInviteCodec.decode(text) }.getOrNull() ?: return null
            return applyJoinInvite(invite, asSpectator = asSpectator)
        }

        // 3. Classic InviteLinkCodec URI (`mcg://join?room=...` or `mcg://join?pb=...`)
        InviteLinkCodec.decode(text)?.let { payload ->
            val ok = joinRoomByPayload(payload, _uiState.value.joinTransportKind, asSpectator = asSpectator)
            return if (ok) "Joining Room ${payload.roomCode}" else null
        }

        // 4. Direct HTTP URL for Local Wi-Fi Web Host (restricted strictly to RFC 1918 LAN / loopback hosts)
        if (isLocalLanWebHostUrl(text)) {
            _uiState.update { it.copy(pendingInviteNotice = "Open local table in browser: $text") }
            return "Open local table in browser: $text"
        }

        // 5. The browser version's link to a table (`…/#join=CODE`), which is always an internet room
        InviteLinkCodec.roomCodeFromWebLink(text)?.let { code ->
            val ok = joinRoomByPayload(InviteLinkPayload(roomCode = code), TransportChannelKind.INTERNET_WEBRTC, asSpectator = asSpectator)
            return if (ok) "Joining Room $code" else null
        }

        // 6. Bare 6-character room code
        val clean = text.uppercase().filter { it.isLetterOrDigit() }
        if (clean.length == 6) {
            val ok = joinRoomByPayload(InviteLinkPayload(roomCode = clean), TransportChannelKind.INTERNET_WEBRTC, asSpectator = asSpectator)
            return if (ok) "Joining Room $clean" else null
        }

        return null
    }

    internal fun isLocalLanWebHostUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || trimmed.length > 512) return false
        val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        if (uri.userInfo != null) return false
        val host = uri.host?.lowercase() ?: return false
        if (uri.port != -1 && uri.port !in 1..65535) return false
        return LocalWebHostServer.isStrictLocalIpOrLoopback(host)
    }

    /** Builds a compact universal [JoinInviteCodec.JoinInvite] reflecting the current lobby or active table. */
    fun buildJoinInviteForCurrentLobby(): JoinInviteCodec.JoinInvite {
        val st = _uiState.value
        val activeTable = st.screen as? AppScreen.ActiveTable
        val lobby = st.screen as? AppScreen.Lobby
        val preset = activeTable?.controller?.preset
            ?: lobby?.preset
            ?: st.roomState.previewPresetId?.let { registry.getPreset(it) }
            ?: registry.getPreset("spades")
            ?: registry.allPresets().first()
        val ruleset = activeTable?.controller?.ruleset ?: lobby?.ruleset ?: preset.defaultRuleset
        // An open room says how to reach it, whatever connection its lobby was opened with.
        val syncMode = when {
            activeTable != null -> st.activeSyncMode ?: activeTable.controller.playMode
            st.roomState.isActive -> playModeFor(st.roomState.transportKind)
            else -> lobby?.initialPlayMode ?: PlayMode.WEBRTC_P2P
        }

        val channel = when {
            st.webHostRunning && st.webHostUrl.isNotBlank() -> JoinInviteCodec.JoinChannel.LOCAL_WEB_HOST
            syncMode == PlayMode.USB_DIRECT_P2P -> JoinInviteCodec.JoinChannel.USB_DIRECT
            syncMode == PlayMode.LAN_TCP_P2P -> JoinInviteCodec.JoinChannel.LOCAL_LAN
            syncMode == PlayMode.NEARBY_P2P -> JoinInviteCodec.JoinChannel.OFFLINE_NEARBY
            syncMode == PlayMode.BLUETOOTH_P2P -> JoinInviteCodec.JoinChannel.BLUETOOTH
            syncMode == PlayMode.SMS_MMS_RCS -> JoinInviteCodec.JoinChannel.SMS_MMS_RCS
            syncMode == PlayMode.ULTRASONIC_AUDIO -> JoinInviteCodec.JoinChannel.ULTRASONIC_AUDIO
            else -> JoinInviteCodec.JoinChannel.INTERNET_WEBRTC
        }

        val lanHost = when (channel) {
            JoinInviteCodec.JoinChannel.LOCAL_LAN ->
                st.activeLanHostIp.ifBlank { LanSocketTransport.resolveLocalIpv4Address().orEmpty() }
            JoinInviteCodec.JoinChannel.USB_DIRECT ->
                st.usbDirectIp.ifBlank {
                    transportFactory?.activeUsbBoundIp()
                        ?: UsbDirectTransport.detectUsbOnlyInterfaceIp()
                        ?: "127.0.0.1"
                }
            else -> ""
        }
        val lanPort = when (channel) {
            JoinInviteCodec.JoinChannel.LOCAL_LAN -> st.activeLanHostPort.takeIf { it > 0 } ?: (transportFactory?.activeLanBoundPort() ?: 0)
            JoinInviteCodec.JoinChannel.USB_DIRECT -> st.usbDirectPort
            else -> 0
        }

        return JoinInviteCodec.JoinInvite(
            channel = channel,
            hostName = st.profile.displayName,
            roomCode = st.roomState.roomCode,
            webUrl = if (channel == JoinInviteCodec.JoinChannel.LOCAL_WEB_HOST) st.webHostUrl else "",
            lanHost = lanHost,
            lanPort = lanPort,
            presetId = preset.id,
            rulesetCode = RulesetCodec.toShareCode(ruleset),
            turnCode = if (syncMode.isAsyncTurnExchange) exportCurrentTurnCode().orEmpty() else "",
            matchId = activeTable?.controller?.matchId.orEmpty()
        )
    }

    fun buildJoinInviteCode(): String {
        val invite = buildJoinInviteForCurrentLobby()
        // An inline turn too large for the receiver's limits falls back to a room-only invite.
        return runCatching { JoinInviteCodec.encode(invite) }
            .getOrElse { JoinInviteCodec.encode(invite.copy(turnCode = "")) }
    }

    fun buildJoinInviteDeepLink(): String = JoinInviteCodec.buildDeepLink(buildJoinInviteCode())

    /**
     * A link to the room that opens in any browser, for people without this app. Null when a browser
     * couldn't join: not an internet room, or one on a relay the published website doesn't use.
     */
    fun buildWebInviteLink(): String? {
        val room = _uiState.value.roomState
        if (!room.isActive || room.transportKind != TransportChannelKind.INTERNET_WEBRTC || room.roomCode.length != 6) return null
        val relay = _uiState.value.networkSettings.signalingServerUrl.trim().trimEnd('/')
        if (!relay.equals(NetworkSettings().signalingServerUrl, ignoreCase = true)) return null
        return InviteLinkCodec.webJoinLink(PUBLISHED_WEB_BUILD_URL, room.roomCode)
    }

    private fun localizedGameName(preset: PresetMetadata): String =
        CatalogLocalizationRegistry.resolvePreset(preset.id, _uiState.value.effectiveLocale.code)?.displayName ?: preset.displayName

    /** Applies a decoded [JoinInviteCodec.JoinInvite] received via QR, NFC, ultrasonic audio, deep link, or share sheet. */
    fun applyJoinInvite(invite: JoinInviteCodec.JoinInvite, asSpectator: Boolean = false): String? {
        // If invite carries an inline turn packet, apply it immediately!
        if (invite.turnCode.isNotBlank()) {
            val target = if (invite.channel == JoinInviteCodec.JoinChannel.ULTRASONIC_AUDIO) PlayMode.ULTRASONIC_AUDIO else PlayMode.SMS_MMS_RCS
            return importTurnCode(invite.turnCode, targetMode = target)
        }

        val preset = invite.presetId.takeIf { it.isNotBlank() }?.let { registry.getPreset(it) }
            ?: registry.getPreset("spades")
            ?: registry.allPresets().first()
        val ruleset = invite.rulesetCode.takeIf { it.isNotBlank() }?.let {
            runCatching { RulesetCodec.fromShareCode(it) }.getOrNull()
        } ?: preset.defaultRuleset

        return when (invite.channel) {
            JoinInviteCodec.JoinChannel.INTERNET_WEBRTC -> {
                val code = invite.roomCode.trim().uppercase()
                if (code.length == 6) {
                    val ok = joinRoomByPayload(
                        InviteLinkPayload(roomCode = code, presetId = preset.id, rulesetCode = invite.rulesetCode.ifBlank { null }),
                        TransportChannelKind.INTERNET_WEBRTC,
                        asSpectator = asSpectator
                    )
                    if (ok) "Joining Internet Room $code" else null
                } else null
            }
            JoinInviteCodec.JoinChannel.LOCAL_LAN -> {
                if (invite.lanHost.isNotBlank() && invite.lanPort in 1..65535) {
                    if (!LocalWebHostServer.isAllowedLocalHostHeader(invite.lanHost)) {
                        _uiState.update { it.copy(pendingInviteNotice = "Rejected non-local LAN invite host") }
                        return null
                    }
                    val ok = joinLanDirectHost(invite.lanHost, invite.lanPort, preset = preset, ruleset = ruleset, asSpectator = asSpectator)
                    if (ok) "Connecting to LAN host ${invite.lanHost}:${invite.lanPort}" else null
                } else if (invite.roomCode.isNotBlank()) {
                    val ok = joinRoomByPayload(
                        InviteLinkPayload(roomCode = invite.roomCode, presetId = preset.id),
                        TransportChannelKind.LOCAL_LAN,
                        asSpectator = asSpectator
                    )
                    if (ok) "Scanning LAN for ${invite.hostName.ifBlank { "host" }} (${invite.roomCode.uppercase()})" else null
                } else {
                    val notice = "Select ${invite.hostName.ifBlank { "host" }}'s table in Nearby Lobbies"
                    navigateHome(HomeTab.LOBBIES)
                    setLobbyChannelFilter(TransportChannelKind.LOCAL_LAN)
                    _uiState.update { it.copy(pendingInviteNotice = notice) }
                    notice
                }
            }
            JoinInviteCodec.JoinChannel.USB_DIRECT -> {
                if (invite.lanHost.isNotBlank() && !LocalWebHostServer.isAllowedLocalHostHeader(invite.lanHost)) {
                    _uiState.update { it.copy(pendingInviteNotice = "Rejected non-local USB invite host") }
                    return null
                }
                val hostIp = invite.lanHost.ifBlank { UsbDirectTransport.detectUsbInterfaceIp() ?: "127.0.0.1" }
                val port = invite.lanPort.takeIf { it in 1..65535 } ?: UsbDirectTransport.DEFAULT_USB_TCP_PORT
                val ok = joinUsbDirectHost(
                    hostIp, port, preset = preset, ruleset = ruleset, asSpectator = asSpectator,
                    inviteRoomCode = invite.roomCode
                )
                if (ok) "Connecting over USB to $hostIp:$port" else null
            }
            JoinInviteCodec.JoinChannel.OFFLINE_NEARBY -> {
                if (!_uiState.value.radios.nearby) {
                    _uiState.update { it.copy(pendingInviteNotice = NEARBY_UNAVAILABLE_NOTICE) }
                    return null
                }
                if (invite.roomCode.isNotBlank()) {
                    val ok = joinRoomByPayload(
                        InviteLinkPayload(roomCode = invite.roomCode, presetId = preset.id),
                        TransportChannelKind.OFFLINE_NEARBY,
                        asSpectator = asSpectator
                    )
                    if (ok) "Scanning Nearby Offline for ${invite.hostName.ifBlank { "host" }} (${invite.roomCode.uppercase()})" else null
                } else {
                    val notice = "Select ${invite.hostName.ifBlank { "host" }}'s table in Nearby Lobbies"
                    navigateHome(HomeTab.LOBBIES)
                    setLobbyChannelFilter(TransportChannelKind.OFFLINE_NEARBY)
                    _uiState.update { it.copy(pendingInviteNotice = notice) }
                    notice
                }
            }
            JoinInviteCodec.JoinChannel.BLUETOOTH -> {
                if (!_uiState.value.radios.bluetooth) {
                    _uiState.update { it.copy(pendingInviteNotice = BLUETOOTH_UNAVAILABLE_NOTICE) }
                    return null
                }
                val code = invite.roomCode.trim().uppercase()
                if (code.isBlank()) return null
                val ok = joinRoomByPayload(
                    InviteLinkPayload(roomCode = code, presetId = preset.id),
                    TransportChannelKind.BLUETOOTH,
                    asSpectator = asSpectator
                )
                if (ok) "Looking for ${invite.hostName.ifBlank { "host" }}'s Bluetooth table ($code)" else null
            }
            JoinInviteCodec.JoinChannel.LOCAL_WEB_HOST -> {
                if (invite.webUrl.isNotBlank() && !isLocalLanWebHostUrl(invite.webUrl)) {
                    _uiState.update { it.copy(pendingInviteNotice = "Rejected non-local Web Host URL in invite") }
                    return null
                }
                val notice = if (invite.webUrl.isNotBlank()) "Join in any browser: ${invite.webUrl}" else "Local Wi-Fi Browser table invite"
                _uiState.update { it.copy(pendingInviteNotice = notice) }
                notice
            }
            JoinInviteCodec.JoinChannel.SMS_MMS_RCS,
            JoinInviteCodec.JoinChannel.QR_CODE,
            JoinInviteCodec.JoinChannel.NFC_TAP -> {
                keepReplacedTable()
                _uiState.update {
                    it.copy(
                        screen = AppScreen.Lobby(preset = preset, ruleset = ruleset, initialPlayMode = PlayMode.SMS_MMS_RCS),
                        pendingInviteNotice = "Ready for turn-by-turn ${localizedGameName(preset)} with ${invite.hostName.ifBlank { "opponent" }}"
                    )
                }
                "Opened ${localizedGameName(preset)} turn-by-turn lobby"
            }
            JoinInviteCodec.JoinChannel.ULTRASONIC_AUDIO -> {
                keepReplacedTable()
                _uiState.update {
                    it.copy(
                        screen = AppScreen.Lobby(preset = preset, ruleset = ruleset, initialPlayMode = PlayMode.ULTRASONIC_AUDIO),
                        pendingInviteNotice = "Ready for Ultrasonic Audio ${localizedGameName(preset)} with ${invite.hostName.ifBlank { "opponent" }}"
                    )
                }
                "Opened ${localizedGameName(preset)} Ultrasonic Audio lobby"
            }
        }
    }

    // --- Direct USB Cable & Direct LAN Host / Join ---

    fun startUsbDirectHost(port: Int = UsbDirectTransport.DEFAULT_USB_TCP_PORT): Boolean {
        cancelPendingJoin()
        val st = _uiState.value
        val activeTable = st.screen as? AppScreen.ActiveTable
        val roomCode = st.roomState.roomCode.ifBlank { "USBDIR" }
        val result = transportFactory?.hostUsbDirect(
            port = port,
            profile = st.profile,
            roomCode = roomCode,
            onStatus = { status ->
                _uiState.update { it.copy(usbDirectStatus = status) }
            },
            onError = { err ->
                sessionCoordinator.reportError(err)
                _uiState.update { it.copy(usbDirectStatus = err) }
                syncRoomState()
            }
        )
        val ip = transportFactory?.activeUsbBoundIp()
            ?: UsbDirectTransport.detectUsbOnlyInterfaceIp()
            ?: "127.0.0.1"
        val boundPort = result?.second ?: port
        if (result != null) {
            if (activeTable != null) {
                sessionCoordinator.updateActiveMatchContext(activeTable.controller.matchId, activeTable.controller.seats)
                sessionCoordinator.switchLiveTransport(
                    newTransport = result.first,
                    kind = TransportChannelKind.USB_DIRECT,
                    isHost = true,
                    roomCode = roomCode,
                    statusMessage = "USB Direct host on $ip:$boundPort",
                )
                publishSeatViews(resendAll = true)
            } else {
                sessionCoordinator.attachTransport(result.first, TransportChannelKind.USB_DIRECT)
            }
        }
        _uiState.update {
            it.copy(
                usbDirectIp = ip,
                usbDirectPort = boundPort,
                usbDirectStatus = if (result != null || transportFactory == null) {
                    "USB Direct hosting on $ip:$boundPort"
                } else {
                    it.usbDirectStatus.ifBlank { "Unable to start USB Direct host" }
                },
                roomState = sessionCoordinator.roomState.value
            )
        }
        return result != null || transportFactory == null
    }

    fun joinUsbDirectHost(
        hostIp: String,
        port: Int = UsbDirectTransport.DEFAULT_USB_TCP_PORT,
        preset: PresetMetadata? = null,
        ruleset: Ruleset? = null,
        asSpectator: Boolean = false,
        inviteRoomCode: String? = null
    ): Boolean {
        val cleanHost = hostIp.trim()
        if (!LocalWebHostServer.isAllowedLocalHostHeader(cleanHost) || port !in 1..65535) {
            _uiState.update { it.copy(pendingInviteNotice = "Rejected non-local USB host or invalid port") }
            return false
        }
        val st = _uiState.value
        val activeTable = st.screen as? AppScreen.ActiveTable
        val roomCode = inviteRoomCode?.trim()?.takeIf { it.isNotBlank() }
            ?: st.roomState.roomCode.ifBlank { "USBDIR" }
        invalidatePendingHostAttempt()
        val gen = pendingJoinGen.incrementAndGet()

        // First commit wins: the transport callback and the caller can both see the other's flag.
        val joinCommitted = AtomicBoolean(false)

        fun commitUsbJoin(hostPeerId: String?) {
            if (pendingJoinGen.get() != gen || !joinCommitted.compareAndSet(false, true)) return
            reportJoinOutcome(gen, null)
            joinedAddress = TransportChannelKind.USB_DIRECT to "$cleanHost:$port"
            sessionCoordinator.joinRoom(
                roomCode = roomCode,
                hostPeerId = hostPeerId,
                transportKind = TransportChannelKind.USB_DIRECT,
                asSpectator = asSpectator,
                sendHello = true
            )
            // A resync may have replaced the table's controller while the link was dialing: hand off the
            // table currently on screen if it is still the same match, never the pre-dial snapshot.
            val currentTable = (_uiState.value.screen as? AppScreen.ActiveTable)
                ?.takeIf { activeTable != null && it.controller.matchId == activeTable.controller.matchId }
            if (currentTable != null) {
                sessionCoordinator.requestResync(currentTable.controller.matchId)
            }
            _uiState.update { cur ->
                val onScreenTable = (cur.screen as? AppScreen.ActiveTable)
                    ?.takeIf { activeTable != null && it.controller.matchId == activeTable.controller.matchId }
                val nextScreen = if (activeTable != null) {
                    onScreenTable?.copy(isNetworked = true) ?: cur.screen
                } else if (preset != null) {
                    AppScreen.Lobby(preset = preset, ruleset = ruleset ?: preset.defaultRuleset, initialPlayMode = PlayMode.USB_DIRECT_P2P)
                } else cur.screen
                cur.copy(
                    screen = nextScreen,
                    activeSyncMode = if (onScreenTable != null) PlayMode.USB_DIRECT_P2P else cur.activeSyncMode,
                    usbDirectIp = cleanHost,
                    usbDirectPort = port,
                    usbDirectStatus = "Connected over USB ($cleanHost:$port)",
                    roomState = sessionCoordinator.roomState.value
                )
            }
        }

        if (transportFactory == null) {
            commitUsbJoin(null)
            return true
        }

        val transportAttached = AtomicBoolean(false)
        val joinedFired = AtomicBoolean(false)
        val joinedHostPeer = AtomicReference<String?>(null)
        val syncError = AtomicReference<String?>(null)
        val liveTransport = transportFactory.connectDirectUsb(
            hostIp = cleanHost,
            port = port,
            profile = st.profile,
            roomCode = roomCode,
            onStatus = { status -> _uiState.update { it.copy(usbDirectStatus = status) } },
            onJoined = { hostPeerId ->
                if (pendingJoinGen.get() != gen) return@connectDirectUsb
                joinedHostPeer.set(hostPeerId)
                joinedFired.set(true)
                if (transportAttached.get()) {
                    commitUsbJoin(hostPeerId)
                }
            },
            onError = { err ->
                if (pendingJoinGen.get() != gen) return@connectDirectUsb
                syncError.compareAndSet(null, err)
                reportJoinOutcome(gen, err)
                sessionCoordinator.reportError(err)
                _uiState.update {
                    it.copy(
                        usbDirectStatus = err,
                        pendingInviteNotice = err,
                        roomState = sessionCoordinator.roomState.value
                    )
                }
            }
        )
        if (liveTransport == null || syncError.get() != null) {
            transportFactory.stopActiveTransport()
            val errMsg = syncError.get() ?: "Unable to connect over USB to $cleanHost:$port"
            sessionCoordinator.reportError(errMsg)
            _uiState.update {
                it.copy(
                    usbDirectStatus = errMsg,
                    pendingInviteNotice = errMsg,
                    roomState = sessionCoordinator.roomState.value
                )
            }
            return false
        }
        if (activeTable != null) {
            sessionCoordinator.switchLiveTransport(
                newTransport = liveTransport,
                kind = TransportChannelKind.USB_DIRECT,
                isHost = false,
                roomCode = roomCode,
                statusMessage = "Connecting over USB ($cleanHost:$port)…"
            )
        } else {
            sessionCoordinator.attachTransport(liveTransport, TransportChannelKind.USB_DIRECT)
        }
        transportAttached.set(true)
        if (joinedFired.get()) {
            commitUsbJoin(joinedHostPeer.get())
        } else {
            _uiState.update { cur ->
                cur.copy(
                    usbDirectIp = cleanHost,
                    usbDirectPort = port,
                    usbDirectStatus = "Connecting over USB to $cleanHost:$port…",
                    roomState = sessionCoordinator.roomState.value
                )
            }
        }
        return true
    }

    /** [onReady] runs once the listener is bound; [onFailed] when hosting fails, now or later. */
    fun startLanDirectHost(onReady: (() -> Unit)? = null, onFailed: ((String) -> Unit)? = null): Boolean {
        cancelPendingJoin()
        val st = _uiState.value
        val activeTable = st.screen as? AppScreen.ActiveTable
        val preset = activeTable?.controller?.preset
            ?: (st.screen as? AppScreen.Lobby)?.preset
            ?: registry.getPreset("spades")
            ?: registry.allPresets().first()
        val ruleset = activeTable?.controller?.ruleset
            ?: (st.screen as? AppScreen.Lobby)?.ruleset
            ?: preset.defaultRuleset
        val seatCount = activeTable?.controller?.seats?.size ?: activeLobbySeatCount
        val roomCode = if (activeTable != null) {
            st.roomState.roomCode.ifBlank {
                sessionCoordinator.hostRoom(preset, ruleset, seatCount, TransportChannelKind.LOCAL_LAN)
            }
        } else {
            sessionCoordinator.hostRoom(preset, ruleset, seatCount, TransportChannelKind.LOCAL_LAN)
        }

        val liveTransport = transportFactory?.hostTransport(
            kind = TransportChannelKind.LOCAL_LAN,
            profile = st.profile,
            settings = st.networkSettings,
            starTopology = preset.fairPlayForSeatCount(seatCount) == FairPlayMode.HOST_DEALT,
            maxPeers = seatCount.coerceIn(2, 32),
            presetId = preset.id,
            roomCode = roomCode,
            onRoomReady = {
                val ip = LanSocketTransport.resolveLocalIpv4Address().orEmpty()
                val port = transportFactory.activeLanBoundPort()
                _uiState.update {
                    it.copy(
                        activeLanHostIp = ip,
                        activeLanHostPort = port,
                        activeLanHostDisplay = if (ip.isNotBlank() && port > 0) "$ip:$port" else ""
                    )
                }
                onReady?.invoke()
            },
            onError = { err ->
                sessionCoordinator.reportError(err)
                syncRoomState()
                onFailed?.invoke(err)
            }
        )
        if (transportFactory == null) onReady?.invoke()
        if (liveTransport != null) {
            if (activeTable != null) {
                sessionCoordinator.updateActiveMatchContext(activeTable.controller.matchId, activeTable.controller.seats)
                sessionCoordinator.switchLiveTransport(
                    newTransport = liveTransport,
                    kind = TransportChannelKind.LOCAL_LAN,
                    isHost = true,
                    roomCode = roomCode,
                    statusMessage = "Hosting Same Wi-Fi LAN",
                )
                publishSeatViews(resendAll = true)
            } else {
                sessionCoordinator.attachTransport(liveTransport, TransportChannelKind.LOCAL_LAN)
            }
        }
        syncRoomState()
        return liveTransport != null || transportFactory == null
    }

    fun joinLanDirectHost(
        hostIp: String,
        port: Int,
        preset: PresetMetadata? = null,
        ruleset: Ruleset? = null,
        asSpectator: Boolean = false
    ): Boolean {
        val cleanHost = hostIp.trim()
        if (!LocalWebHostServer.isAllowedLocalHostHeader(cleanHost) || port !in 1..65535) {
            _uiState.update { it.copy(pendingInviteNotice = "Rejected non-local LAN host or invalid port") }
            return false
        }
        val st = _uiState.value
        val activeTable = st.screen as? AppScreen.ActiveTable
        val roomCode = st.roomState.roomCode.ifBlank { "LAN001" }
        invalidatePendingHostAttempt()
        val gen = pendingJoinGen.incrementAndGet()

        // First commit wins: the transport callback and the caller can both see the other's flag.
        val joinCommitted = AtomicBoolean(false)

        fun commitLanJoin(hostPeerId: String?) {
            if (pendingJoinGen.get() != gen || !joinCommitted.compareAndSet(false, true)) return
            reportJoinOutcome(gen, null)
            joinedAddress = TransportChannelKind.LOCAL_LAN to "$cleanHost:$port"
            sessionCoordinator.joinRoom(
                roomCode = roomCode,
                hostPeerId = hostPeerId,
                transportKind = TransportChannelKind.LOCAL_LAN,
                asSpectator = asSpectator,
                sendHello = true
            )
            // A resync may have replaced the table's controller while the link was dialing: hand off the
            // table currently on screen if it is still the same match, never the pre-dial snapshot.
            val currentTable = (_uiState.value.screen as? AppScreen.ActiveTable)
                ?.takeIf { activeTable != null && it.controller.matchId == activeTable.controller.matchId }
            if (currentTable != null) {
                sessionCoordinator.requestResync(currentTable.controller.matchId)
            }
            _uiState.update { cur ->
                val onScreenTable = (cur.screen as? AppScreen.ActiveTable)
                    ?.takeIf { activeTable != null && it.controller.matchId == activeTable.controller.matchId }
                val nextScreen = if (activeTable != null) {
                    onScreenTable?.copy(isNetworked = true) ?: cur.screen
                } else if (preset != null) {
                    AppScreen.Lobby(preset = preset, ruleset = ruleset ?: preset.defaultRuleset, initialPlayMode = PlayMode.LAN_TCP_P2P)
                } else cur.screen
                cur.copy(
                    screen = nextScreen,
                    activeSyncMode = if (onScreenTable != null) PlayMode.LAN_TCP_P2P else cur.activeSyncMode,
                    roomState = sessionCoordinator.roomState.value
                )
            }
        }

        if (transportFactory == null) {
            commitLanJoin(null)
            return true
        }

        val transportAttached = AtomicBoolean(false)
        val joinedFired = AtomicBoolean(false)
        val joinedHostPeer = AtomicReference<String?>(null)
        val syncError = AtomicReference<String?>(null)
        val liveTransport = transportFactory.connectDirectLan(
            hostIp = cleanHost,
            port = port,
            profile = st.profile,
            onJoined = { hostPeerId ->
                if (pendingJoinGen.get() != gen) return@connectDirectLan
                joinedHostPeer.set(hostPeerId)
                joinedFired.set(true)
                if (transportAttached.get()) {
                    commitLanJoin(hostPeerId)
                }
            },
            onError = { err ->
                if (pendingJoinGen.get() != gen) return@connectDirectLan
                syncError.compareAndSet(null, err)
                reportJoinOutcome(gen, err)
                sessionCoordinator.reportError(err)
                _uiState.update {
                    it.copy(
                        pendingInviteNotice = err,
                        roomState = sessionCoordinator.roomState.value
                    )
                }
            }
        )
        if (liveTransport == null || syncError.get() != null) {
            transportFactory.stopActiveTransport()
            val errMsg = syncError.get() ?: "Unable to connect to LAN host $cleanHost:$port"
            sessionCoordinator.reportError(errMsg)
            _uiState.update {
                it.copy(
                    pendingInviteNotice = errMsg,
                    roomState = sessionCoordinator.roomState.value
                )
            }
            return false
        }
        if (activeTable != null) {
            sessionCoordinator.switchLiveTransport(
                newTransport = liveTransport,
                kind = TransportChannelKind.LOCAL_LAN,
                isHost = false,
                roomCode = roomCode,
                statusMessage = "Connecting to LAN $cleanHost:$port…"
            )
        } else {
            sessionCoordinator.attachTransport(liveTransport, TransportChannelKind.LOCAL_LAN)
        }
        transportAttached.set(true)
        if (joinedFired.get()) {
            commitLanJoin(joinedHostPeer.get())
        } else {
            _uiState.update { cur ->
                cur.copy(
                    pendingInviteNotice = "Connecting to LAN host $cleanHost:$port…",
                    roomState = sessionCoordinator.roomState.value
                )
            }
        }
        return true
    }

    // --- Local Wi-Fi Browser Host ---

    fun startLocalWebHost(context: Context? = null, preferredPort: Int = 8088, indexHtmlBytes: ByteArray? = null) {
        if (localWebHostServer?.isRunning == true) return
        val effectiveCtx = context?.applicationContext ?: appContext
        val sessionGen = browserHostSessionGen.incrementAndGet()
        synchronized(browserTokenToSeat) { browserTokenToSeat.clear(); parkedBrowserTokens.clear() }
        val htmlProvider: () -> ByteArray = {
            indexHtmlBytes ?: runCatching {
                effectiveCtx?.assets?.open("web/index.html")?.use { it.readBytes() }
            }.getOrNull() ?: "<html><body><h2>Multiplayer Card Games Web Host</h2></body></html>".toByteArray(Charsets.UTF_8)
        }
        val pin = "%04d".format(java.security.SecureRandom().nextInt(10_000))
        val server = LocalWebHostServer(
            indexHtmlProvider = htmlProvider,
            bridge = createWebHostBridge(sessionGen),
            joinPin = pin,
            webBuildSource = offlineWebBuildStore
        )
        localWebHostServer = server
        LocalWebHostService.claim(this) { stopLocalWebHost(effectiveCtx) }
        server.start(
            preferredPort = preferredPort,
            bindAddress = LocalWebHostServer.resolvePreferredLanBindAddress(),
            onStarted = { _, urls -> synchronized(browserHostLifecycleLock) {
                // Under the lock stop takes to end this generation, so a stop can't slip in between
                // this check and publishing the address (and then leave a dead address showing).
                if (browserHostSessionGen.get() != sessionGen) return@start
                failedSeatTransports.remove(TransportChannelKind.LOCAL_WEB_HOST)
                val primary = urls.firstOrNull().orEmpty()
                val qrUrl = if (primary.isNotBlank()) "$primary/?pin=$pin" else ""
                // Keep the lock-screen notification URL free of the table PIN
                val foregroundProtected = effectiveCtx == null || primary.isBlank() ||
                    LocalWebHostService.start(effectiveCtx, primary, _uiState.value.effectiveLocale.code)
                _uiState.update {
                    it.copy(
                        webHostRunning = true,
                        webHostUrl = qrUrl,
                        webHostUrls = urls,
                        webHostPin = pin,
                        pendingInviteNotice = if (foregroundProtected) it.pendingInviteNotice
                        else "Web Host is running, but Android blocked background protection. Keep the app open while guests play."
                    )
                }
                refreshSeatConnectionsView()
                notifyWebStateChanged()
                synchronized(syncModeLock) {
                    webHostPendingSyncSwitch?.let { pending ->
                        webHostPendingSyncSwitch = null
                        // Only the request that started this host, for the Match it was made on.
                        if (pending.request == syncSwitchRequest.get()) commitSyncMode(PlayMode.LOCAL_WEB_HOST, pending.matchId)
                    }
                }
            } },
            onError = { err -> synchronized(browserHostLifecycleLock) {
                if (browserHostSessionGen.get() != sessionGen) return@start
                // A mixed table offers a retry for this, like any other connection that failed to start.
                failedSeatTransports += TransportChannelKind.LOCAL_WEB_HOST
                webHostPendingSyncSwitch = null
                LocalWebHostService.release(this)
                _uiState.update {
                    it.copy(
                        webHostRunning = false,
                        webHostPin = "",
                        pendingInviteNotice = "Web Host error: $err"
                    )
                }
                refreshSeatConnectionsView()
            } }
        )
    }

    // --- Kept copy of the browser version (served offline by the Wi-Fi Browser Host) ---

    /** One worker, so a delete and a download queued right after it always run in the order asked. */
    private val offlineWebBuildScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    /** The cancel switch of the latest download; each download has its own. */
    @Volatile private var offlineWebBuildCancel = java.util.concurrent.atomic.AtomicBoolean(false)
    /** Bumped by every On, Off or erase; only the latest request may change the shown status. */
    private val offlineWebBuildRequest = AtomicLong(0L)
    /** Held while starting a request and while a request checks it is the latest and updates the status, so the two can't interleave. */
    private val offlineWebBuildStatusLock = Any()

    private fun newOfflineWebBuildRequest(transform: (OfflineWebBuildStatus) -> OfflineWebBuildStatus): Long =
        synchronized(offlineWebBuildStatusLock) {
            val request = offlineWebBuildRequest.incrementAndGet()
            _uiState.update { it.copy(offlineWebBuild = transform(it.offlineWebBuild)) }
            request
        }

    private fun updateOfflineWebBuildIfLatest(request: Long, transform: (OfflineWebBuildStatus) -> OfflineWebBuildStatus) {
        synchronized(offlineWebBuildStatusLock) {
            if (offlineWebBuildRequest.get() != request) return
            _uiState.update { it.copy(offlineWebBuild = transform(it.offlineWebBuild)) }
        }
    }

    /**
     * Turns keeping a copy of the browser version on or off. On downloads it from the published site
     * (this needs internet once); off deletes it, and the Wi-Fi Browser Host then sends guests to the
     * published site instead. Off by default.
     */
    fun setKeepOfflineWebBuild(keep: Boolean) {
        val store = offlineWebBuildStore ?: return
        if (keep) {
            if (_uiState.value.offlineWebBuild.downloading) return
            offlineWebBuildCancel.set(true)
            val cancel = java.util.concurrent.atomic.AtomicBoolean(false)
            offlineWebBuildCancel = cancel
            val request = newOfflineWebBuildRequest {
                it.copy(downloading = true, downloadedBytes = 0L, totalBytes = 0L, error = null)
            }
            offlineWebBuildScope.launch {
                if (cancel.get()) return@launch
                var lastReported = -1L
                val result = runCatching {
                    store.download(
                        onProgress = { done, total ->
                            // Report about every 256 KB so the progress bar moves without flooding the UI.
                            if (done == total || done - lastReported >= 256 * 1024) {
                                lastReported = done
                                updateOfflineWebBuildIfLatest(request) { it.copy(downloadedBytes = done, totalBytes = total) }
                            }
                        },
                        isCancelled = { cancel.get() }
                    )
                }
                val status = OfflineWebBuildStatus.from(store.keptManifest())
                updateOfflineWebBuildIfLatest(request) {
                    status.copy(
                        error = result.exceptionOrNull()?.takeUnless { cancel.get() }?.let { e ->
                            "Couldn't download the web version: ${e.message ?: "check your internet connection"}"
                        }
                    )
                }
            }
        } else {
            offlineWebBuildCancel.set(true)
            val request = newOfflineWebBuildRequest { it.copy(downloading = false, error = null) }
            offlineWebBuildScope.launch {
                val removed = store.delete()
                val status = OfflineWebBuildStatus.from(store.keptManifest())
                updateOfflineWebBuildIfLatest(request) {
                    status.copy(error = if (removed) null else "Couldn't remove all of the kept web version. Try again.")
                }
            }
        }
    }

    /** Stops any download and removes the kept copy now. Returns false if a copy is still there. */
    private fun eraseOfflineWebBuild(): Boolean {
        offlineWebBuildCancel.set(true)
        val request = newOfflineWebBuildRequest { it.copy(downloading = false, error = null) }
        val removed = offlineWebBuildStore?.eraseNow() ?: true
        val status = OfflineWebBuildStatus.from(offlineWebBuildStore?.keptManifest())
        updateOfflineWebBuildIfLatest(request) { status }
        return removed
    }

    /** Held while a Browser Host start publishes its result and while stop ends that generation. */
    private val browserHostLifecycleLock = Any()

    fun stopLocalWebHost(context: Context? = null) {
        synchronized(browserHostLifecycleLock) { browserHostSessionGen.incrementAndGet() }
        // Only the screen that owns the running host stops its foreground service; tearing down an
        // older screen must not strip a newer screen's host of its protection and Stop action.
        val owned = LocalWebHostService.release(this)
        localWebHostServer?.stop()
        localWebHostServer = null
        synchronized(browserTokenToSeat) { browserTokenToSeat.clear(); parkedBrowserTokens.clear() }
        val effectiveCtx = context?.applicationContext ?: appContext
        if (effectiveCtx != null && owned) {
            LocalWebHostService.stop(effectiveCtx)
        }
        _uiState.update {
            it.copy(
                webHostRunning = false,
                webHostUrl = "",
                webHostUrls = emptyList(),
                webHostPin = "",
                webHostPlayers = emptyMap()
            )
        }
        webHostPendingSyncSwitch = null
        // A table synced through the Browser Host goes back to the mode it had before.
        val active = _uiState.value.screen as? AppScreen.ActiveTable
        if (active != null && _uiState.value.activeSyncMode == PlayMode.LOCAL_WEB_HOST) {
            val previous = syncModeBeforeWebHost
            _uiState.update {
                it.copy(
                    screen = active.copy(isNetworked = previous?.isLiveNetworked ?: active.controller.playMode.isLiveNetworked),
                    activeSyncMode = previous,
                    tableTick = it.tableTick + 1
                )
            }
        }
        syncModeBeforeWebHost = null
        // The browser Players' reservations are gone, so their Seats wait for them again.
        activeMixedHub?.markBrowserSeatsWaiting()
        // Mid-match, the Seat Connections view shows the host address; drop it now.
        refreshSeatConnectionsView()
    }

    private fun notifyWebStateChanged() {
        webStateVersion.incrementAndGet()
        localWebHostServer?.notifyStateChanged()
        publishSeatViews()
    }

    /** Hash of the last Seat View sent to each peer, so an unchanged view isn't sent again. */
    private val lastSentSeatViews = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /**
     * The Hub sends each connected Guest a Seat View of its own Seat, and every other peer a
     * Spectator's view. Guests never get the deal seed or moves, so they can't rebuild other
     * Players' hands. [resendTo] peers get a view even if it hasn't changed (a Guest whose move was
     * refused waits for one); [resendAll] does that for everyone.
     */
    private fun publishSeatViews(resendTo: Set<String> = emptySet(), resendAll: Boolean = false) {
        val room = sessionCoordinator.roomState.value
        if (!room.isActive || !room.isHost) return
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val controller = active.controller
        if (!active.isNetworked || controller.isSeatViewMirror) return
        val me = _uiState.value.profile.publicKeyHex
        val peers = sessionCoordinator.connectedPeerIds() + resendTo
        for (peer in peers) {
            // A placeholder isn't a device: a link that claims one gets no Seat's view.
            if (peer.isBlank() || peer == me || MixedSeatHub.isPlaceholderPeerId(peer)) continue
            val seat = controller.seats.firstOrNull { !it.isAi && it.peerId == peer }?.seatIndex ?: SeatViews.SPECTATOR
            val view = runCatching { SeatViews.forSeat(controller, seat) }.getOrNull() ?: continue
            val key = (view.view.contentHashCode() * 31 + view.position) * 31 + view.dealNumber
            if (!resendAll && peer !in resendTo && lastSentSeatViews[peer] == key) continue
            lastSentSeatViews[peer] = key
            sessionCoordinator.sendSeatView(peer, view)
        }
    }

    /** A seat a browser guest may hold: not AI, not the host, and not owned by a live P2P peer. */
    private fun isBrowserClaimableSeat(seat: Seat): Boolean =
        activeMixedHub?.let { hub ->
            // On a mixed table only Seats set to Wi-Fi Browser Host take browser guests.
            // A Seat that still has its Player (it switched here from another connection) waits for
            // the Hub to let someone else take it: the table PIN alone doesn't hand over a Player's Seat.
            !seat.isAi && hub.connectionOf(seat.seatIndex) == com.cardgames.core.multiplayer.ConnectionKind.WIFI_BROWSER_HOST &&
                hub.ownerOf(seat.seatIndex) == null && !hub.isHeldForItsPlayer(seat.seatIndex)
        } ?: (!seat.isAi &&
            seat.peerId != _uiState.value.profile.publicKeyHex &&
            (seat.peerId.isBlank() || seat.peerId.startsWith("open-") ||
                seat.peerId.startsWith("web-seat-") || seat.peerId.startsWith("local-")))

    /**
     * True if a browser reservation for [seatIdx] still belongs to that seat at the current table (or lobby).
     * Reservations can go stale when the host switches games or a match assigns the seat to someone else.
     */
    private fun browserReservationValid(seatIdx: Int): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable
        if (active != null) {
            val seat = active.controller.seats.getOrNull(seatIdx) ?: return false
            return isBrowserClaimableSeat(seat)
        }
        return seatIdx in 1 until activeLobbySeatCount.coerceAtLeast(2)
    }

    private fun dropBrowserReservation(token: String) {
        synchronized(browserTokenToSeat) {
            val removed = browserTokenToSeat.remove(token) ?: return
            if (browserTokenToSeat.values.none { it.first == removed.first }) {
                _uiState.update { it.copy(webHostPlayers = it.webHostPlayers - removed.first) }
            }
        }
        notifyWebStateChanged()
    }

    /** Resolves [token] to its seat only while that reservation is valid for the current table. */
    private fun validBrowserSeatForToken(token: String): Pair<Int, String>? =
        // One locked step, so a token a switch parks and returns meanwhile isn't dropped by a stale check.
        synchronized(browserTokenToSeat) {
            val entry = browserTokenToSeat[token] ?: return null
            if (browserReservationValid(entry.first)) return entry
            dropBrowserReservation(token)
            null
        }

    /** The bridge the Browser Host would serve now, for tests that drive browser joins without a socket. */
    internal fun browserHostBridgeForTest(): CardWebHostBridge = createWebHostBridge(browserHostSessionGen.get())

    private fun createWebHostBridge(sessionGen: Long): CardWebHostBridge = object : CardWebHostBridge {
        override fun currentStateVersion(): Long = webStateVersion.get()

        override fun currentLobbySnapshot(): CardWebLobbySnapshot {
            val st = _uiState.value
            val activeTable = st.screen as? AppScreen.ActiveTable
            val lobby = st.screen as? AppScreen.Lobby
            val preset = activeTable?.controller?.preset
                ?: lobby?.preset
                ?: registry.getPreset("spades")
                ?: registry.allPresets().first()
            val seats = activeTable?.controller?.seats ?: (0 until activeLobbySeatCount.coerceIn(2, preset.maxPlayers)).map { idx ->
                when {
                    idx == 0 -> Seat(0, st.profile.publicKeyHex, st.profile.displayName)
                    st.webHostPlayers.containsKey(idx) -> Seat(idx, "web-seat-$idx", st.webHostPlayers[idx]!!)
                    else -> Seat(idx, "", "Open Seat ${idx + 1}", isAi = false)
                }
            }
            return CardWebLobbySnapshot(
                hostDisplayName = st.profile.displayName,
                gameTitle = st.customGameNames[preset.id]
                    ?: CatalogLocalizationRegistry.resolvePreset(preset.id, st.effectiveLocale.code)?.displayName
                    ?: preset.displayName,
                presetId = preset.id,
                fairPlayLabel = preset.fairPlayForSeatCount(seats.size).let {
                    GameplayLocalization.fairPlayBadge(it.name, st.effectiveLocale.code, fallback = it.shortBadge)
                },
                seats = seats,
                hostLanguageCode = st.effectiveLocale.code
            )
        }

        override fun currentTableSnapshotForSeat(seatIndex: Int): TableUiSnapshot? {
            if (browserHostSessionGen.get() != sessionGen) return null
            val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return null
            // Always scope browser snapshots strictly to the token's own seat, even when the
            // underlying controller retains PASS_AND_PLAY mode (S05).
            return active.controller.snapshot(
                defaultViewerSeat = seatIndex,
                localeTag = _uiState.value.effectiveLocale.code,
                forceViewerSeat = true
            )
        }

        override fun joinBrowserPlayer(displayName: String, existingToken: String?): CardWebJoinResult =
            joinBrowserPlayer(displayName, existingToken, pinVerified = true)

        override fun joinBrowserPlayer(displayName: String, existingToken: String?, pinVerified: Boolean): CardWebJoinResult =
            synchronized(browserTokenToSeat) {
                if (browserHostSessionGen.get() != sessionGen) {
                    return CardWebJoinResult(ok = false, error = "Browser host session has ended")
                }
                if (!existingToken.isNullOrBlank()) {
                    // Reconnect only if the reservation still matches a seat at the current table.
                    validBrowserSeatForToken(existingToken)?.let { (seatIdx, savedName) ->
                        if (activeMixedHub?.markBrowserJoined(seatIdx) == true) refreshSeatConnectionsView()
                        return CardWebJoinResult(ok = true, token = existingToken, seatIndex = seatIdx, displayName = savedName)
                    }
                }
                // Let past the PIN only to reclaim its token's Seat, which moved on meanwhile: no fresh Seat.
                if (!pinVerified) return CardWebJoinResult(ok = false, error = "Your Seat has changed. Enter the table PIN to join again.")
                val cleanName = BotIdentityCatalog.sanitizeHumanName(displayName, fallback = "Browser Guest")
                val active = _uiState.value.screen as? AppScreen.ActiveTable
                val maxSeats = active?.controller?.seats?.size ?: activeLobbySeatCount.coerceAtLeast(2)
                val takenSeats = browserTokenToSeat.values.map { it.first }.toMutableSet()
                val room = sessionCoordinator.roomState.value
                if (active == null && room.isActive) {
                    // Exclude seats explicitly claimed by live P2P peers AND reserve slots for
                    // unclaimed connected P2P guests so browser seats never overwrite P2P peers (#08).
                    val claimedByLivePeers = room.claimedSeats.filterValues { it in room.connectedPeers }
                    takenSeats.addAll(claimedByLivePeers.keys)
                    val unclaimedNonHostCount = room.connectedPeers.keys.count { peerId ->
                        peerId != _uiState.value.profile.publicKeyHex &&
                            peerId !in claimedByLivePeers.values
                    }
                    var remainingToReserve = unclaimedNonHostCount
                    for (idx in 1 until maxSeats) {
                        if (remainingToReserve <= 0) break
                        if (idx !in takenSeats) {
                            takenSeats += idx
                            remainingToReserve--
                        }
                    }
                }
                val candidateSeat = (1 until maxSeats).firstOrNull { idx ->
                    if (idx in takenSeats) return@firstOrNull false
                    if (active != null) {
                        val s = active.controller.seats.getOrNull(idx) ?: return@firstOrNull false
                        // Mid-match browser joins may only claim open non-AI human/web seats;
                        // never hand out an active AI seat whose controller keeps playing it (#12).
                        isBrowserClaimableSeat(s)
                    } else true
                } ?: return CardWebJoinResult(
                    ok = false,
                    error = if (active != null) {
                        "Match already started — open seats can only be joined in the lobby"
                    } else {
                        "All seats are currently taken"
                    }
                )

                val token = "web-${PeerChannelCrypto.randomNonceHex(16)}"
                browserTokenToSeat[token] = candidateSeat to cleanName
                _uiState.update { st ->
                    st.copy(webHostPlayers = st.webHostPlayers + (candidateSeat to cleanName))
                }
                // A mixed table's browser Seat waits (no Hub autoplay) until its Player registers here.
                if (activeMixedHub?.markBrowserJoined(candidateSeat) == true) {
                    // An AI that held the Seat meanwhile hands it back, as when a device joins live.
                    val controller = active?.controller
                    if (controller != null && candidateSeat in controller.botHeldSeats) {
                        sessionCoordinator.withTakeoverLock { controller.setSeatBotTakeover(candidateSeat, false) }
                        sessionCoordinator.broadcastBotTakeover(controller.matchId, candidateSeat, botHolding = false)
                        _uiState.update { it.copy(tableTick = it.tableTick + 1) }
                    }
                    refreshSeatConnectionsView()
                }
                notifyWebStateChanged()
                CardWebJoinResult(ok = true, token = token, seatIndex = candidateSeat, displayName = cleanName)
            }

        override fun resolveSeatForToken(token: String): Pair<Int, String>? {
            if (browserHostSessionGen.get() != sessionGen) return null
            return validBrowserSeatForToken(token)
        }

        // Under the reservation lock, which a connection switch takes to revoke a Seat's tokens.
        override fun isParkedToken(token: String): Boolean =
            browserHostSessionGen.get() == sessionGen &&
                synchronized(browserTokenToSeat) { parkedBrowserTokens.values.any { token in it.first } }

        // Under the reservation lock both reads see the same side of a park or unpark.
        override fun seatTableOrParked(token: String): Pair<Pair<Pair<Int, String>, TableUiSnapshot?>?, Boolean> =
            synchronized(browserTokenToSeat) {
                val seated = seatAndTableForToken(token)
                seated to (seated == null && isParkedToken(token))
            }

        override fun seatAndTableForToken(token: String): Pair<Pair<Int, String>, TableUiSnapshot?>? =
            synchronized(browserTokenToSeat) {
                val seat = resolveSeatForToken(token) ?: return@synchronized null
                seat to currentTableSnapshotForSeat(seat.first)
            }

        // The token is checked and the move made under the reservation lock: a connection switch
        // that revokes this Seat's tokens waits, so a checked token can't act after it moved on.
        override fun submitBrowserPlayCards(token: String, cardIds: List<Int>): CardWebActionResult =
            withTableMoveLocks { submitBrowserPlayCardsLocked(token, cardIds) }

        private fun submitBrowserPlayCardsLocked(token: String, cardIds: List<Int>): CardWebActionResult {
            if (browserHostSessionGen.get() != sessionGen) {
                return CardWebActionResult(false, "Browser host session has ended")
            }
            val (seatIdx, _) = validBrowserSeatForToken(token)
                ?: return CardWebActionResult(false, "Please join a seat first")
            if (cardIds.isEmpty() || cardIds.size > 64) {
                return CardWebActionResult(false, "Select between 1 and 64 cards")
            }
            val active = _uiState.value.screen as? AppScreen.ActiveTable
                ?: return CardWebActionResult(false, "Match has not started yet")
            val controller = active.controller
            val snap = controller.snapshot(
                defaultViewerSeat = seatIdx,
                localeTag = _uiState.value.effectiveLocale.code,
                forceViewerSeat = true
            )
            val chosen = snap.handCards.filter { it.id in cardIds }
            if (chosen.isEmpty()) return CardWebActionResult(false, "Select at least one card")
            val res = controller.playSelectedCardsWithResult(seatIdx, chosen)
            if (!res.accepted) return CardWebActionResult(false, res.reason ?: "Illegal play")
            if (active.isNetworked) {
                sendSeatMove(controller, seatIdx, "PLAY:$seatIdx:${chosen.joinToString(",") { it.id.toString() }}")
            }
            recordDealReplayIfComplete(controller)
            _uiState.update { it.copy(tableTick = it.tableTick + 1) }
            afterMixedTableChange()
            notifyWebStateChanged()
            return CardWebActionResult(true)
        }

        override fun currentCallouts(): List<ShownCallout> {
            val st = _uiState.value
            return (st.screen as? AppScreen.ActiveTable)?.let { st.callouts.at(it.controller.matchId) }.orEmpty()
        }

        override fun submitBrowserCallout(token: String, callout: QuickCallout): CardWebActionResult = synchronized(browserTokenToSeat) {
            val (seat, _) = resolveSeatForToken(token) ?: return CardWebActionResult(false, "Please join a seat first")
            val active = _uiState.value.screen as? AppScreen.ActiveTable
                ?: return CardWebActionResult(false, "Match has not started yet")
            val said = TableMessage.Callout(active.controller.matchId, seat, callout)
            // One that follows another too soon is left out, as it is for everyone else.
            if (showCallout(said, TableCallouts.HUB_GAP_MS) && active.isNetworked) sessionCoordinator.sendCallout(said)
            CardWebActionResult(true)
        }

        // The token is checked and the move made under the reservation lock: a connection switch
        // that revokes this Seat's tokens waits, so a checked token can't act after it moved on.
        override fun submitBrowserAction(token: String, actionId: String): CardWebActionResult =
            withTableMoveLocks { submitBrowserActionLocked(token, actionId) }

        private fun submitBrowserActionLocked(token: String, actionId: String): CardWebActionResult {
            if (browserHostSessionGen.get() != sessionGen) {
                return CardWebActionResult(false, "Browser host session has ended")
            }
            val (seatIdx, _) = validBrowserSeatForToken(token)
                ?: return CardWebActionResult(false, "Please join a seat first")
            if (actionId.isBlank() || actionId.length > 64 || actionId.startsWith("NEXT_DEAL:")) {
                return CardWebActionResult(false, "Invalid action")
            }
            val active = _uiState.value.screen as? AppScreen.ActiveTable
                ?: return CardWebActionResult(false, "Match has not started yet")
            val controller = active.controller
            val effectiveAction = if (actionId == "NEXT_DEAL") "NEXT_DEAL:${nextNonZeroSeed()}" else actionId
            val ok = controller.triggerAction(seatIdx, effectiveAction)
            if (!ok) return CardWebActionResult(false, "Action not available right now")
            if (active.isNetworked) {
                sendSeatMove(controller, seatIdx, "ACT:$seatIdx:$effectiveAction")
            }
            recordDealReplayIfComplete(controller)
            _uiState.update { it.copy(tableTick = it.tableTick + 1) }
            afterMixedTableChange()
            notifyWebStateChanged()
            return CardWebActionResult(true)
        }
    }

    // --- Asynchronous Turn-by-Turn Sync (SMS / MMS / RCS / QR / NFC / Ultrasonic Audio) ---

    private val highestImportedTurnSequenceByMatch = ConcurrentHashMap<String, Int>()
    private val highestAcceptedReplySequenceByMatch = ConcurrentHashMap<String, Int>()

    /** Key of the Hub whose turn codes this device follows, by Match. */
    private val turnHubSigners = ConcurrentHashMap<String, String>()

    private fun computeTurnSequence(dealNumber: Int, actionCount: Int): Int =
        dealNumber * 100_000 + actionCount

    /**
     * The turn code to send now: on a Guest's table, a reply with the move made on it; on the Hub, a
     * view of the Seat on turn for that Player's device. Null when there's nothing to send.
     */
    fun exportCurrentTurnPacket(lastActionSummary: String = ""): MessageTurnCodec.TurnPacket? {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return null
        // Never offer a turn recipients would reject (unusable signing key, too many moves).
        return runCatching { buildTurnPacket(active.controller, lastActionSummary) }
            .onFailure { err ->
                _uiState.update { it.copy(pendingInviteNotice = "Cannot share this turn: ${err.message}") }
            }.getOrNull()
    }

    /** This device's own Seat on a table it hosts: the Seat with its key, else its name, else the first human. */
    private fun hubOwnSeat(controller: TableMatchController): Int {
        val me = _uiState.value.profile
        controller.seats.firstOrNull { !it.isAi && it.peerId == me.publicKeyHex }?.let { return it.seatIndex }
        val myName = me.displayName.trim()
        if (myName.isNotEmpty()) {
            controller.seats.firstOrNull { !it.isAi && it.displayName.equals(myName, ignoreCase = true) }?.let { return it.seatIndex }
        }
        return controller.seats.firstOrNull { !it.isAi }?.seatIndex ?: 0
    }

    /** The Seat a turn code from this Hub goes to: a human on turn who plays on another device. */
    private fun turnCodeRecipientSeat(controller: TableMatchController): Int? {
        if (activeMixedHub != null) return mixedTurnCodeSeatOnTurn()
        val snap = controller.snapshot()
        if (snap.dealComplete) return null
        val seat = controller.seats.firstOrNull { it.seatIndex == snap.activeSeatIndex } ?: return null
        if (seat.isAi || seat.seatIndex in controller.botHeldSeats || seat.seatIndex == hubOwnSeat(controller)) return null
        return seat.seatIndex
    }

    /** Throws when the code can't be built so a receiver accepts it (see [MessageTurnCodec]). */
    private fun buildTurnPacket(controller: TableMatchController, summary: String): MessageTurnCodec.TurnPacket? {
        val profile = _uiState.value.profile
        val baseSequence = computeTurnSequence(controller.dealNumber, controller.currentActionCount())
        if (controller.isSeatViewMirror) {
            val moves = SeatViews.pendingMoves(controller)
            if (moves.isEmpty()) return null
            val sequence = maxOf(baseSequence, (highestImportedTurnSequenceByMatch[controller.matchId] ?: 0) + 1)
            return MessageTurnCodec.createReplyPacket(
                matchId = controller.matchId,
                presetId = controller.preset.id,
                dealNumber = controller.dealNumber,
                position = controller.currentActionCount() - moves.size,
                seatIndex = controller.snapshot().viewingSeatIndex,
                actions = moves,
                profile = profile,
                turnSequence = sequence,
                lastActionSummary = summary
            )
        }
        val seat = turnCodeRecipientSeat(controller) ?: return null
        val sequence = maxOf(baseSequence, (highestAcceptedReplySequenceByMatch[controller.matchId] ?: 0) + 1)
        controller.noteTurnSequence(sequence)
        val view = SeatViews.forSeat(
            controller, seat,
            logLines = SeatViews.TURN_CODE_LOG_LINES, shareKeys = false
        )
        val effectiveSummary = if (controller.pendingChoiceSeatIndex() == seat && summary.isBlank()) {
            val seatLabel = controller.seats.firstOrNull { it.seatIndex == seat }?.displayName ?: "Seat ${seat + 1}"
            "Finish your choice: $seatLabel"
        } else {
            summary
        }
        return MessageTurnCodec.createViewPacket(view, controller.preset.id, profile, sequence, effectiveSummary)
    }

    fun exportCurrentTurnCode(lastActionSummary: String = ""): String? =
        exportCurrentTurnPacket(lastActionSummary)?.let { runCatching { MessageTurnCodec.encode(it) }.getOrNull() }

    fun exportCurrentTurnCompressedBytes(lastActionSummary: String = ""): ByteArray? =
        exportCurrentTurnPacket(lastActionSummary)?.let { runCatching { MessageTurnCodec.encodeCompressedBytes(it) }.getOrNull() }

    fun exportCurrentTurnShareMessage(lastActionSummary: String = ""): String? {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return null
        val packet = exportCurrentTurnPacket(lastActionSummary) ?: return null
        val loc = _uiState.value.effectiveLocale.code
        val gameName = GameBuilder.gameName(active.controller.preset, active.controller.ruleset, loc)
        val nextSeatIdx = active.controller.snapshot(localeTag = loc).activeSeatIndex
        val nextName = active.controller.seats.firstOrNull { it.seatIndex == nextSeatIdx }?.displayName
        return runCatching {
            MessageTurnCodec.formatShareMessage(gameName = gameName, packet = packet, nextPlayerName = nextName, localeTag = loc)
        }.getOrNull()
    }

    private fun refreshTurnSyncPacket(
        controller: TableMatchController,
        lastActionSummary: String,
        triggerPrompt: Boolean = false
    ) {
        // A turn recipients cannot verify or import is never offered; tell the sender why instead.
        val encoded = runCatching {
            buildTurnPacket(controller, lastActionSummary)?.let { it to MessageTurnCodec.encode(it) }
        }
        val (packet, code) = encoded.getOrElse { err ->
            _uiState.update {
                it.copy(
                    lastTurnMessageCode = null,
                    lastTurnShareText = null,
                    pendingTurnSyncPrompt = false,
                    pendingInviteNotice = "Cannot share this turn: ${err.message}"
                )
            }
            return
        } ?: run {
            // Nothing to send yet (this device moves next, or a Guest hasn't moved).
            _uiState.update { it.copy(lastTurnMessageCode = null, lastTurnShareText = null, pendingTurnSyncPrompt = false) }
            return
        }
        val loc = _uiState.value.effectiveLocale.code
        val gameName = GameBuilder.gameName(controller.preset, controller.ruleset, loc)
        val nextSeatIdx = controller.snapshot(localeTag = loc).activeSeatIndex
        val nextName = controller.seats.firstOrNull { it.seatIndex == nextSeatIdx }?.displayName
        val shareText = MessageTurnCodec.formatShareMessage(gameName = gameName, packet = packet, nextPlayerName = nextName, localeTag = loc)
        _uiState.update {
            it.copy(
                lastTurnMessageCode = code,
                lastTurnShareText = shareText,
                pendingTurnSyncPrompt = triggerPrompt
            )
        }
    }

    /** Why the last recognised turn code was refused; read by [importRawPayload]. */
    @Volatile private var lastImportRejection: String? = null

    private fun rejectImport(reason: String): String? {
        lastImportRejection = reason
        _uiState.update { it.copy(pendingInviteNotice = reason) }
        return null
    }

    /** What a pasted code did, so the import dialog can tell a refused turn from an unknown code. */
    sealed interface RawImportResult {
        data class Imported(val notice: String) : RawImportResult
        data class Rejected(val reason: String) : RawImportResult
        data object Unrecognized : RawImportResult
    }

    fun importRawPayload(raw: String): RawImportResult {
        lastImportRejection = null
        val notice = handleIncomingRawPayload(raw)
        val rejection = lastImportRejection
        lastImportRejection = null
        return when {
            notice != null -> RawImportResult.Imported(notice)
            rejection != null -> RawImportResult.Rejected(rejection)
            else -> RawImportResult.Unrecognized
        }
    }

    /** An external turn waiting for the user's confirmation, kept here so a rotation doesn't drop it. */
    @Volatile var pendingExternalTurn: String? = null
        set(value) {
            field = value
            pendingExternalTurnTable = value?.let { activeTableMatchId() }
        }

    /** The Match on screen when [pendingExternalTurn] arrived; its freshness checks assume that table. */
    @Volatile private var pendingExternalTurnTable: String? = null

    private fun activeTableMatchId(): String? =
        (_uiState.value.screen as? AppScreen.ActiveTable)?.controller?.matchId

    /**
     * Whether the waiting turn can still be imported: the table on screen must be the one it arrived
     * on. Otherwise a turn that was stale for that table could skip its checks against a newer one,
     * so it is refused and has to be opened again.
     */
    fun pendingExternalTurnStillApplies(): Boolean = activeTableMatchId() == pendingExternalTurnTable

    /**
     * What the turn-import prompt can honestly say about [packet]'s signer. A valid signature only
     * proves that the key inside the packet signed it, so it means something only when that key is
     * one this device already holds for the Match.
     */
    fun externalTurnSigner(packet: MessageTurnCodec.TurnPacket): ExternalTurnSigner {
        if (packet.signatureHex.isBlank() && !PeerChannelCrypto.isValidEd25519Hex(packet.senderPeerId)) {
            return ExternalTurnSigner.UNSIGNED
        }
        if (!packet.verifySignature()) return ExternalTurnSigner.BAD_SIGNATURE
        val known = if (packet.isReply) {
            val controller = (_uiState.value.screen as? AppScreen.ActiveTable)?.controller
                ?.takeIf { it.matchId == packet.matchId }
            controller?.seats?.firstOrNull { it.seatIndex == packet.seatIndex }?.peerId
                ?.takeIf { PeerChannelCrypto.isValidEd25519Hex(it) }
                ?: turnReplySigners[packet.matchId to packet.seatIndex]
                ?: activeMixedHub?.takeIf { it.matchId == packet.matchId }?.ownerOf(packet.seatIndex)
        } else {
            turnHubSigners[packet.matchId]
        }
        return when (known) {
            null -> ExternalTurnSigner.FIRST_CONTACT
            packet.senderPeerId -> ExternalTurnSigner.KNOWN_KEY
            else -> ExternalTurnSigner.CHANGED_KEY
        }
    }

    fun importTurnCode(rawCodeOrLink: String, targetMode: PlayMode? = null): String? {
        val packet = runCatching { MessageTurnCodec.decode(rawCodeOrLink) }.getOrNull() ?: return null
        return applyDecodedTurnPacket(packet, targetMode ?: PlayMode.SMS_MMS_RCS)
    }

    fun importTurnCompressedBytes(bytes: ByteArray, targetMode: PlayMode = PlayMode.ULTRASONIC_AUDIO): String? {
        val packet = runCatching { MessageTurnCodec.decodeCompressedBytes(bytes) }.getOrNull() ?: return null
        return applyDecodedTurnPacket(packet, targetMode)
    }

    /** The mode of the turn code being imported, kept with a key change that waits for approval. */
    @Volatile private var importTargetMode: PlayMode = PlayMode.SMS_MMS_RCS

    private fun askKeyChange(change: PendingKeyChange): String? {
        _uiState.update { it.copy(pendingKeyChange = change) }
        return rejectImport("${change.displayName}'s device has a new key. Check it with them, then accept or decline.")
    }

    /**
     * Accepts the new key in [AppUiState.pendingKeyChange] for its Seat (or Hub) and imports the
     * turn code that brought it. Only the key that was current when the code arrived is replaced,
     * and the replacement stands only if that turn code is accepted: a stale or refused code puts
     * the old key back, so the old device can still play.
     */
    fun acceptPendingKeyChange(): String? {
        val change = _uiState.value.pendingKeyChange ?: return null
        _uiState.update { it.copy(pendingKeyChange = null) }
        val seat = change.seatIndex
        val hub = activeMixedHub
        if (seat == null || hub == null) return acceptKeyChangeLocked(change)
        // On a mixed table the swap, the import and any rollback are one step for movers and live
        // binds, and the approval holds only while the Seat still plays by turn code: a Seat that has
        // since moved to a live connection mustn't become bindable by the new key.
        return withTableMoveLocks {
            sessionCoordinator.withTakeoverLock {
                if (!hub.isTurnCodeSeat(seat)) rejectImport("That key change no longer applies: the Seat changed connection.")
                else acceptKeyChangeLocked(change)
            }
        }
    }

    private fun acceptKeyChangeLocked(change: PendingKeyChange): String? {
        val seat = change.seatIndex
        val swapped = swapSigner(change, from = change.oldKey, to = change.newKey)
        if (swapped != null) return rejectImport(swapped)
        lastImportRejection = null
        val notice = applyDecodedTurnPacket(change.packet, change.targetMode)
        if (notice == null || lastImportRejection != null) {
            swapSigner(change, from = change.newKey, to = change.oldKey)
            if (seat != null && activeMixedHub != null) publishSeatViews(resendAll = true)
            if (lastImportRejection == null) return rejectImport("That turn code couldn't be imported, so the old key stays.")
            return null
        }
        if (seat != null && activeMixedHub != null) publishSeatViews(resendAll = true)
        return notice
    }

    /** Moves [change]'s Seat (or Hub) from key [from] to key [to]. Returns why it couldn't, or null. */
    private fun swapSigner(change: PendingKeyChange, from: String, to: String): String? {
        val seat = change.seatIndex
        if (seat == null) {
            return if (turnHubSigners.replace(change.matchId, from, to)) null else "That key change no longer applies."
        }
        val active = (_uiState.value.screen as? AppScreen.ActiveTable)
            ?.takeIf { it.controller.matchId == change.matchId }
            ?: return "That key change is for a Match that isn't open."
        val hub = activeMixedHub
        if (hub != null && !hub.rebindSeatOwner(seat, from, to)) return "That key change no longer applies."
        turnReplySigners.replace(change.matchId to seat, from, to)
        if (active.controller.seats.any { it.seatIndex == seat && it.peerId == from }) {
            rebuildMixedSeats(active) { s -> if (s.seatIndex == seat && s.peerId == from) s.copy(peerId = to) else s }
        }
        return null
    }

    fun declinePendingKeyChange() {
        val change = _uiState.value.pendingKeyChange ?: return
        _uiState.update {
            it.copy(
                pendingKeyChange = null,
                pendingInviteNotice = "Kept ${change.displayName}'s old key. That turn code wasn't imported."
            )
        }
    }

    private fun applyDecodedTurnPacket(packet: MessageTurnCodec.TurnPacket, targetMode: PlayMode): String? {
        importTargetMode = targetMode
        val verified = packet.verifySignature()
        val requiresSignature = packet.signatureHex.isNotBlank() ||
            PeerChannelCrypto.isValidEd25519Hex(packet.senderPeerId)
        if (requiresSignature && !verified) {
            return rejectImport("Rejected tampered turn packet (invalid Ed25519 signature)")
        }
        val active = _uiState.value.screen as? AppScreen.ActiveTable
        fun reject(reason: String): String? = rejectImport(reason)
        val sameMatch = active?.controller?.takeIf { it.matchId == packet.matchId }
        if (packet.isReply) {
            // A reply is for the Hub, which has the Match on screen.
            if (sameMatch == null || sameMatch.isSeatViewMirror) {
                return reject("That's a reply for the device that hosts the Match. Open the Match there, then import it.")
            }
            if (activeMixedHub != null && sessionCoordinator.roomState.value.isHost) {
                return importMixedTurnReply(packet, verified)
            }
            return importTurnReply(packet, verified)
        }
        val view = packet.seatView() ?: return reject("That turn code is damaged.")
        if (sameMatch != null && !sameMatch.isSeatViewMirror ||
            _uiState.value.pausedMatches.any { it.matchId == packet.matchId }
        ) {
            return reject("That turn is for another Player of a Match this device hosts.")
        }
        // Only the Hub that sent the first turn of a Match speaks for it (S15).
        val hubKey = turnHubSigners[packet.matchId]
        if (hubKey != null && !verified) {
            return reject("Rejected turn packet from unauthorized sender for this match")
        }
        if (hubKey != null && packet.senderPeerId != hubKey) {
            val hubName = BotIdentityCatalog.sanitizeHumanName(packet.senderName.take(24), fallback = "The Hub")
            return askKeyChange(PendingKeyChange(packet.matchId, hubName, hubKey, packet.senderPeerId, null, packet, targetMode))
        }
        if (sameMatch != null) {
            // An older turn would roll back what this device already shows (#11, #17). A turn at the
            // same position is new only if it shows something else: the Hub refused a move, or asks
            // for a follow-up choice (a wild card's suit) that doesn't advance its moves. With a move
            // still waiting on the Hub, even the unchanged view is news: the Hub didn't take that move,
            // and the view releases it so the Player can try another.
            val pending = SeatViews.pendingMoves(sameMatch).size
            val base = sameMatch.currentActionCount() - pending
            val older = runCatching {
                val shown = SeatViewCodec.decodeCoded(view.view)
                SeatViews.isOlder(sameMatch, shown, view.position) ||
                    (pending == 0 && sameMatch.showsSeatView(shown, view.position))
            }.getOrDefault(false)
            if (older) return reject("Ignored older turn packet (already on Deal #${sameMatch.dealNumber}, move #$base)")
        }
        val prevImportedSeq = highestImportedTurnSequenceByMatch[packet.matchId] ?: 0
        if (prevImportedSeq > 0 && packet.turnSequence > 0 && packet.turnSequence < prevImportedSeq) {
            return reject("Ignored older turn packet (this match is already further along).")
        }
        val controller = runCatching { SeatViews.guestTable(sameMatch, view, targetMode) }.getOrNull()
            ?.also { it.localeTag = _uiState.value.effectiveLocale.code }
            ?: return reject("Couldn't rebuild that table from the turn code.")
        if (hubKey == null && verified) turnHubSigners[packet.matchId] = packet.senderPeerId
        if (packet.turnSequence > 0) {
            highestImportedTurnSequenceByMatch[packet.matchId] = maxOf(
                highestImportedTurnSequenceByMatch[packet.matchId] ?: 0,
                packet.turnSequence
            )
        }
        val sender = packet.senderName.ifBlank { "opponent" }
        val notice = if (verified) "Imported Deal #${packet.dealNumber} from $sender ✓"
        else "Imported Deal #${packet.dealNumber} from $sender (unsigned)"
        keepReplacedTable(nextMatchId = packet.matchId)
        _uiState.update {
            it.copy(
                screen = AppScreen.ActiveTable(controller = controller, isNetworked = targetMode.isLiveNetworked),
                activeSyncMode = targetMode,
                tableTick = it.tableTick + 1,
                selectedCardIds = emptySet(),
                soloHintAsked = false,
                pendingTurnSyncPrompt = false,
                pendingInviteNotice = notice,
                lastTurnMessageCode = null,
                lastTurnShareText = null,
                // Seat Connections belong to the mixed table they were made for, not an imported match.
                seatConnections = if (mixedHub?.matchId == packet.matchId) it.seatConnections else null
            )
        }
        notifyWebStateChanged()
        return notice
    }

    /** Key that signed each Seat's first turn-code reply, by Match, so nobody else can answer for that Seat. */
    private val turnReplySigners = ConcurrentHashMap<Pair<String, Int>, String>()

    /**
     * A Guest's reply on a turn-code table this device hosts: the moves the Guest made on the view
     * this device sent them. They must answer the latest view, for that Guest's own Seat.
     */
    private fun importTurnReply(packet: MessageTurnCodec.TurnPacket, verified: Boolean): String? {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return null
        val controller = active.controller
        fun reject(reason: String): String? = rejectImport(reason)
        val seat = controller.seats.firstOrNull { it.seatIndex == packet.seatIndex && !it.isAi }
            ?: return reject("That reply is for a Seat no Player holds.")
        if (seat.seatIndex == hubOwnSeat(controller)) return reject("That reply is for your own Seat.")
        // Every reply must be signed, the first one too: it binds the signer to the Seat, and an
        // unsigned one could come from anyone who knows the position.
        if (!verified) return reject("That reply isn't signed, so it can't be checked.")
        val key = controller.matchId to seat.seatIndex
        val bound = seat.peerId.takeIf { PeerChannelCrypto.isValidEd25519Hex(it) } ?: turnReplySigners[key]
        if (bound != null && !verified) {
            return reject("That reply was signed by someone other than ${seat.displayName}.")
        }
        if (bound != null && bound != packet.senderPeerId) {
            return askKeyChange(
                PendingKeyChange(controller.matchId, seat.displayName, bound, packet.senderPeerId, seat.seatIndex, packet, importTargetMode)
            )
        }
        val result = SeatViews.applyReply(controller, packet, seat.seatIndex)
        if (result.controller !== controller) {
            _uiState.update { st ->
                val screen = st.screen as? AppScreen.ActiveTable
                if (screen?.controller !== controller) st
                else st.copy(screen = screen.copy(controller = result.controller), tableTick = st.tableTick + 1)
            }
        }
        result.error?.let { return reject(it) }
        highestAcceptedReplySequenceByMatch[controller.matchId] = maxOf(
            highestAcceptedReplySequenceByMatch[controller.matchId] ?: 0,
            packet.turnSequence
        )
        if (bound == null && verified) turnReplySigners[key] = packet.senderPeerId
        recordDealReplayIfComplete(result.controller)
        val notice = when {
            result.awaitingChoice -> "${seat.displayName} needs a follow-up choice — send them a new turn code."
            !result.turnCompleted -> "${seat.displayName} still has a move to make — send them a new turn code."
            else -> "Imported ${seat.displayName}'s turn ✓"
        }
        _uiState.update { it.copy(selectedCardIds = emptySet(), tableTick = it.tableTick + 1, pendingInviteNotice = notice) }
        val next = result.controller.snapshot().activeSeatIndex
        val nextName = result.controller.seats.firstOrNull { it.seatIndex == next }?.displayName ?: "Seat ${next + 1}"
        val summary = if (result.awaitingChoice) "Finish your choice: ${seat.displayName}" else "Your turn: $nextName"
        refreshTurnSyncPacket(result.controller, lastActionSummary = summary, triggerPrompt = true)
        notifyWebStateChanged()
        return notice
    }

    // --- Mid-Match Live Sync Method Switching ---

    /** Points the session at the active match before a live join, without changing the shown sync mode. */
    /** Clears the last connection error so a new attempt's result is the one shown. */
    fun clearConnectionError() {
        sessionCoordinator.clearError()
        syncRoomState()
    }

    fun prepareLiveSyncSwitch() {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        sessionCoordinator.updateActiveMatchContext(active.controller.matchId, active.controller.seats)
    }

    /**
     * Prepares a turn transfer (QR, message, audio). A table with an active live connection keeps its live
     * sync and only refreshes the exportable turn; other tables switch to the turn-by-turn [targetMode].
     */
    fun prepareTurnTransfer(targetMode: PlayMode, context: Context? = null) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val liveSyncActive = active.isNetworked && sessionCoordinator.roomState.value.isActive
        if (liveSyncActive) {
            refreshTurnSyncPacket(active.controller, lastActionSummary = "Shared current turn", triggerPrompt = false)
        } else {
            switchActiveMatchSyncMode(targetMode, context)
        }
    }

    /** Set while a Browser Host start, asked for as the table's sync mode, has not yet bound. */
    /** A switch to the Browser Host that waits for the server to listen: its Match and request. */
    private class PendingSyncSwitch(val matchId: String, val request: Long)
    @Volatile private var webHostPendingSyncSwitch: PendingSyncSwitch? = null
    /** Bumped by every sync-mode request, so only the latest one may still commit. */
    private val syncSwitchRequest = AtomicLong(0L)
    /** The sync mode before Browser Host took over, restored when the Browser Host stops. */
    @Volatile private var syncModeBeforeWebHost: PlayMode? = null

    /**
     * Held while a sync-mode request is checked and committed, so a newer request can't slip between.
     * It is the Browser Host's lifecycle lock, since a Browser Host start commits under that lock.
     */
    private val syncModeLock: Any get() = browserHostLifecycleLock

    /** Switches the table on screen to [targetMode], but only while it still shows [matchId]. */
    private fun commitSyncMode(targetMode: PlayMode, matchId: String) {
        _uiState.update {
            val active = it.screen as? AppScreen.ActiveTable ?: return@update it
            if (active.controller.matchId != matchId) return@update it
            if (targetMode == PlayMode.LOCAL_WEB_HOST && it.activeSyncMode != PlayMode.LOCAL_WEB_HOST) {
                syncModeBeforeWebHost = it.activeSyncMode
            }
            it.copy(
                screen = active.copy(isNetworked = targetMode.isLiveNetworked),
                activeSyncMode = targetMode,
                tableTick = it.tableTick + 1
            )
        }
        notifyWebStateChanged()
    }

    /**
     * A callback for a host's ready signal that switches the table on screen to [mode], but only if
     * it is still the Match (and the latest sync request) it was made for. The ViewModel runs it, not
     * the dialog's coroutine scope, so closing the dialog that asked doesn't lose it.
     */
    fun syncModeCommitterFor(mode: PlayMode): () -> Unit {
        // Each host attempt is a request of its own: an older attempt's ready signal can't commit.
        val (matchId, request) = synchronized(syncModeLock) {
            webHostPendingSyncSwitch = null
            (_uiState.value.screen as? AppScreen.ActiveTable)?.controller?.matchId to syncSwitchRequest.incrementAndGet()
        }
        return {
            synchronized(syncModeLock) {
                val current = (_uiState.value.screen as? AppScreen.ActiveTable)?.controller?.matchId
                if (matchId != null && current == matchId && syncSwitchRequest.get() == request) {
                    switchActiveMatchSyncMode(mode, appContext)
                }
            }
        }
    }

    fun switchActiveMatchSyncMode(targetMode: PlayMode, context: Context? = null): Unit = synchronized(syncModeLock) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val controller = active.controller
        sessionCoordinator.updateActiveMatchContext(controller.matchId, controller.seats)
        // A newer choice replaces any Browser Host switch still waiting for its server.
        val request = syncSwitchRequest.incrementAndGet()
        webHostPendingSyncSwitch = null

        when (targetMode) {
            PlayMode.LOCAL_WEB_HOST -> {
                // The mode changes only once the server is listening (see startLocalWebHost's onStarted).
                if (!_uiState.value.webHostRunning) {
                    webHostPendingSyncSwitch = PendingSyncSwitch(controller.matchId, request)
                    startLocalWebHost(context)
                    return
                }
            }
            PlayMode.SMS_MMS_RCS, PlayMode.ULTRASONIC_AUDIO -> {
                refreshTurnSyncPacket(controller, lastActionSummary = "Shared current turn", triggerPrompt = false)
            }
            PlayMode.WEBRTC_P2P, PlayMode.LAN_TCP_P2P, PlayMode.NEARBY_P2P, PlayMode.USB_DIRECT_P2P, PlayMode.BLUETOOTH_P2P -> {
                // Keep active table alive while updating transport kind
            }
            else -> Unit
        }
        commitSyncMode(targetMode, controller.matchId)
    }

    /** Clears the notice; with [shown], only if it is still the one on screen and not a newer one. */
    fun clearInviteNotice(shown: String? = null) {
        _uiState.update { if (shown != null && it.pendingInviteNotice != shown) it else it.copy(pendingInviteNotice = null) }
    }

    private fun joinRoomByPayload(
        payload: InviteLinkPayload,
        transportKind: TransportChannelKind,
        asSpectator: Boolean = false
    ): Boolean {
        val state = _uiState.value
        val activeTable = state.screen as? AppScreen.ActiveTable
        val preset = payload.presetId?.let { registry.getPreset(it) }
            ?: registry.getPreset("spades")
            ?: registry.allPresets().first()
        val ruleset = payload.rulesetCode?.let { code ->
            runCatching { RulesetCodec.fromShareCode(code) }.getOrNull()
        } ?: preset.defaultRuleset
        val playMode = playModeFor(transportKind)
        val loc = state.effectiveLocale.code
        val localizedPresetName = GameBuilder.gameName(preset, ruleset, loc)
        invalidatePendingHostAttempt()
        val gen = pendingJoinGen.incrementAndGet()

        // First commit wins: the transport callback and the caller can both see the other's flag.
        val joinCommitted = AtomicBoolean(false)

        fun commitPayloadJoin(hostPeerId: String?) {
            if (pendingJoinGen.get() != gen || !joinCommitted.compareAndSet(false, true)) return
            reportJoinOutcome(gen, null)
            joinedAddress = null
            sessionCoordinator.joinRoom(
                roomCode = payload.roomCode,
                hostPeerId = hostPeerId,
                transportKind = transportKind,
                asSpectator = asSpectator,
                sendHello = true
            )
            if (activeTable != null) {
                sessionCoordinator.requestResync(activeTable.controller.matchId)
            }
            _uiState.update { cur ->
                val keepActiveTable = cur.screen as? AppScreen.ActiveTable
                val nextScreen = if (keepActiveTable != null) {
                    keepActiveTable.copy(isNetworked = true)
                } else {
                    AppScreen.Lobby(preset = preset, ruleset = ruleset, initialPlayMode = playMode)
                }
                cur.copy(
                    screen = nextScreen,
                    activeSyncMode = if (keepActiveTable != null) playMode else cur.activeSyncMode,
                    roomState = sessionCoordinator.roomState.value,
                    pendingInviteNotice = GameplayLocalization.ui("joinedRoomNoticeFormat", loc, payload.roomCode, localizedPresetName)
                )
            }
        }

        if (transportFactory == null) {
            commitPayloadJoin(null)
            return true
        }

        val transportAttached = AtomicBoolean(false)
        val joinedFired = AtomicBoolean(false)
        val joinedHostPeer = AtomicReference<String?>(null)
        val syncError = AtomicReference<String?>(null)
        // A scan still running for the lobby list slows down a Bluetooth connection or makes it fail.
        if (transportKind == TransportChannelKind.BLUETOOTH) stopLobbyDiscovery()
        val liveTransport = transportFactory.joinTransport(
            kind = transportKind,
            roomCode = payload.roomCode,
            profile = state.profile,
            settings = state.networkSettings,
            onJoined = { hostPeerId ->
                if (pendingJoinGen.get() != gen) return@joinTransport
                joinedHostPeer.set(hostPeerId)
                joinedFired.set(true)
                if (transportAttached.get()) {
                    commitPayloadJoin(hostPeerId)
                }
            },
            onError = { err ->
                if (pendingJoinGen.get() != gen) return@joinTransport
                syncError.compareAndSet(null, err)
                reportJoinOutcome(gen, err)
                sessionCoordinator.reportError("Room ${payload.roomCode}: $err")
                _uiState.update {
                    it.copy(
                        roomState = sessionCoordinator.roomState.value,
                        pendingInviteNotice = "Room ${payload.roomCode}: $err"
                    )
                }
            }
        )
        if (liveTransport == null || syncError.get() != null) {
            transportFactory.stopActiveTransport()
            val errMsg = syncError.get() ?: "Unable to join Room ${payload.roomCode}"
            sessionCoordinator.reportError("Room ${payload.roomCode}: $errMsg")
            _uiState.update {
                it.copy(
                    roomState = sessionCoordinator.roomState.value,
                    pendingInviteNotice = "Room ${payload.roomCode}: $errMsg"
                )
            }
            return false
        }
        if (activeTable != null) {
            sessionCoordinator.switchLiveTransport(
                newTransport = liveTransport,
                kind = transportKind,
                isHost = false,
                roomCode = payload.roomCode,
                statusMessage = "Connecting to Room ${payload.roomCode}…"
            )
        } else {
            sessionCoordinator.attachTransport(liveTransport, transportKind)
        }
        transportAttached.set(true)
        if (joinedFired.get()) {
            commitPayloadJoin(joinedHostPeer.get())
        } else {
            _uiState.update {
                it.copy(
                    roomState = sessionCoordinator.roomState.value,
                    pendingInviteNotice = "Connecting to Room ${payload.roomCode}…"
                )
            }
        }
        return true
    }

    private fun handleIncomingLobbySync(sync: TableMessage.LobbySync) {
        val ruleset = runCatching { RulesetCodec.fromShareCode(sync.rulesetCode) }.getOrNull() ?: return
        val boundedSeats = sync.seats.take(32)
        if (boundedSeats.size < 2) return
        if (!sessionCoordinator.roomState.value.isHost) {
            // A Guest's table comes from the Hub's first Seat View, which follows this.
            sessionCoordinator.updateActiveMatchContext(sync.matchId, boundedSeats)
            syncRoomState()
            return
        }
        val preset = registry.getPreset(ruleset.presetId) ?: registry.allPresets().first()
        val playMode = playModeFor(sessionCoordinator.roomState.value.transportKind)
        val controller = TableMatchController(
            matchId = sync.matchId,
            preset = preset,
            ruleset = ruleset,
            playMode = playMode,
            seats = boundedSeats,
            explicitInitialSeed = sync.initialDealSeed.takeIf { it != 0L }
        ).also { it.localeTag = _uiState.value.effectiveLocale.code }
        sessionCoordinator.updateActiveMatchContext(sync.matchId, boundedSeats)
        keepReplacedTable(nextMatchId = sync.matchId)
        _uiState.update {
            it.copy(
                screen = AppScreen.ActiveTable(controller = controller, isNetworked = true),
                activeSyncMode = playMode,
                roomState = sessionCoordinator.roomState.value,
                tableTick = it.tableTick + 1,
                selectedCardIds = emptySet(),
                soloHintAsked = false
            )
        }
        notifyWebStateChanged()
    }

    private fun handleIncomingRulesPreview(preview: TableMessage.LobbyRulesPreview) {
        val preset = registry.getPreset(preview.presetId) ?: return
        val ruleset = runCatching { RulesetCodec.fromShareCode(preview.rulesetCode) }.getOrDefault(preset.defaultRuleset)
        val playMode = playModeFor(sessionCoordinator.roomState.value.transportKind)
        keepReplacedTable()
        _uiState.update { st ->
            val nextScreen = when (st.screen) {
                is AppScreen.Lobby, is AppScreen.ActiveTable ->
                    AppScreen.Lobby(preset = preset, ruleset = ruleset, initialPlayMode = playMode)
                else -> st.screen
            }
            st.copy(
                screen = nextScreen,
                roomState = sessionCoordinator.roomState.value,
                selectedCardIds = emptySet(),
                soloHintAsked = false
            )
        }
    }

    private fun handleIncomingResyncRequest(fromPeerId: String, req: TableMessage.ResyncRequest) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val controller = active.controller
        if (!sessionCoordinator.roomState.value.isHost) return
        if (req.matchId.isBlank() || controller.matchId != req.matchId) return
        if (fromPeerId.isBlank() || fromPeerId != req.peerId) return
        seatReturningPlayer(fromPeerId, req.matchId)
    }

    /** Gives a returning Player their Seat back and a Seat View of it; anyone else gets a Spectator's view. */
    private fun seatReturningPlayer(fromPeerId: String, matchId: String) {
        // Nobody gets the deal seed.
        // Only a Player back as a Player (the coordinator cleared their drop) takes their Seat from the AI.
        // Under the table locks, against the table on screen now: a rebuild for another Seat can't
        // replace it meanwhile and carry the old hold onto its successor.
        withTableMoveLocks {
            sessionCoordinator.withTakeoverLock {
                val current = (_uiState.value.screen as? AppScreen.ActiveTable)?.controller
                    ?.takeIf { it.matchId == matchId } ?: return@withTakeoverLock
                val room = sessionCoordinator.roomState.value
                val returning = fromPeerId !in room.disconnectedPeerIds && room.spectators.none { it.peerId == fromPeerId }
                val seat = current.seats.firstOrNull { !it.isAi && it.peerId == fromPeerId }?.takeIf { returning }
                if (seat != null) {
                    current.setSeatBotTakeover(seat.seatIndex, holding = false)
                    sessionCoordinator.broadcastBotTakeover(current.matchId, seat.seatIndex, botHolding = false)
                }
            }
        }
        _uiState.update { it.copy(roomState = sessionCoordinator.roomState.value, tableTick = it.tableTick + 1) }
        publishSeatViews(resendTo = setOf(fromPeerId))
    }

    /** A Guest's table follows the Hub's Seat Views. */
    private fun handleIncomingSeatView(message: TableMessage.SeatView) {
        val room = sessionCoordinator.roomState.value
        if (room.isHost) return
        val current = (_uiState.value.screen as? AppScreen.ActiveTable)?.controller?.takeIf { it.isSeatViewMirror }
        val playMode = playModeFor(room.transportKind)
        val sameTable = current != null && current.dealNumber == message.dealNumber && current.seatViewPosition == message.position
        val table = runCatching { SeatViews.guestTable(current, message, playMode) }.getOrNull() ?: return
        table.localeTag = _uiState.value.effectiveLocale.code
        val fresh = table !== current
        if (fresh) {
            sessionCoordinator.updateActiveMatchContext(table.matchId, table.seats)
            keepReplacedTable(nextMatchId = table.matchId)
        }
        countFinishedMatch(table)
        // Cards that come back after a move say why; the note goes once the table moves on, not with a second copy of it.
        val refused = GameplayLocalization.hint("moveNotLegal", table.localeTag)
        _uiState.update {
            it.copy(
                screen = if (fresh) AppScreen.ActiveTable(controller = table, isNetworked = true) else it.screen,
                tableValidationMessage = if (table.moveRefused) refused else it.tableValidationMessage?.takeIf { shown -> sameTable || shown != refused },
                activeSyncMode = playMode,
                roomState = sessionCoordinator.roomState.value,
                tableTick = it.tableTick + 1,
                selectedCardIds = if (fresh) emptySet() else it.selectedCardIds,
                soloHintAsked = if (fresh) false else it.soloHintAsked
            )
        }
    }


    private fun handleIncomingBotTakeover(takeover: TableMessage.SeatBotTakeover) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        if (active.controller.matchId != takeover.matchId) return
        active.controller.setSeatBotTakeover(takeover.seatIndex, takeover.botHolding)
        _uiState.update { it.copy(roomState = sessionCoordinator.roomState.value, tableTick = it.tableTick + 1) }
        refreshSeatConnectionsView()
        notifyWebStateChanged()
    }

    /** A browser host has no Seat for this device (any more): leave, so the room has a place. */
    private fun leaveTableWithoutASeat() {
        val screen = _uiState.value.screen
        val table = screen as? AppScreen.ActiveTable
        if (table != null && !table.controller.isSeatViewMirror) return
        if (table != null) finishExitingActiveTable(table) else leaveP2pRoom()
        _uiState.update {
            it.copy(
                screen = if (it.screen is AppScreen.Lobby || table != null) AppScreen.Home else it.screen,
                leftTable = null,
                pendingInviteNotice = if (table != null) "You no longer have a Seat at the host's table." else "The host has no free room-code Seat for you."
            )
        }
    }

    private fun handleApprovedHouseRuleProposal(matchId: String, key: String, value: String) {
        // Under the table locks, so a mixed-table rebuild finishes first and the change lands on the
        // table it installed, not on the one being replaced.
        val applied = withTableMoveLocks {
            val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return@withTableMoveLocks false
            // Only a ballot opened for the Match now on the table changes its rules: not one from an
            // earlier Match, nor one opened in the lobby before any Match.
            if (active.controller.matchId != matchId) return@withTableMoveLocks false
            active.controller.applyHouseRuleForNextDeal(key, value)
            true
        }
        if (!applied) return
        _uiState.update { it.copy(roomState = sessionCoordinator.roomState.value, tableTick = it.tableTick + 1) }
        notifyWebStateChanged()
    }

    /**
     * Sends a move this Guest made to the Hub, tagged with the position it was made from (this Deal
     * and the move's index), so a browser Hub applies it instead of asking for a resync.
     */
    private fun sendSeatMove(controller: TableMatchController, seatIndex: Int, entry: String) {
        val history = controller.currentActionHistory()
        // Every caller has already applied the move here, so it is in the history (last, if not found by text).
        val index = history.lastIndexOf(entry).takeIf { it >= 0 } ?: (history.size - 1).coerceAtLeast(0)
        sessionCoordinator.broadcastMove(controller.matchId, seatIndex, entry, RemoteMoveGate.sequenceOf(controller.dealNumber, index))
    }

    private fun handleRemoteSeatMove(matchId: String, authorizedSeatIndex: Int, encodedAction: String, sequenceNumber: Int): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        if (active.controller.matchId != matchId) return false
        // Enforce that the encoded serialized action targets the exact seat authorized by
        // MultiplayerSessionCoordinator so no peer can spoof another seat's move (#13, S07).
        // Parsed once, the way the engine reads it, for the Seat check, the gate and the shuffle.
        val move = RemoteMoveGate.parse(encodedAction) ?: return false
        if (move.seat != authorizedSeatIndex) return false
        // Same position check as the browser Hub: a move only applies from the position it was made
        // at, so a repeated "next deal" can't replace the deal the first one just started.
        when (RemoteMoveGate.check(active.controller, authorizedSeatIndex, encodedAction, sequenceNumber)) {
            // A refused move still answers with the current view: the Guest's mirror holds the move
            // as pending and waits, actions off, until a view comes back.
            RemoteMoveGate.Verdict.IGNORE, RemoteMoveGate.Verdict.RESYNC -> {
                active.controller.seats.firstOrNull { it.seatIndex == authorizedSeatIndex }?.peerId
                    ?.let { publishSeatViews(resendTo = setOf(it)) }
                return false
            }
            RemoteMoveGate.Verdict.APPLY -> Unit
        }
        // The Hub picks the next Deal's shuffle itself: a Guest that chose it would know every hand.
        val action = move.forHub(hubSeed = nextNonZeroSeed())
        if (!active.controller.applySerializedAction(action)) {
            // The Guest waits for an answer before it can move again.
            active.controller.seats.firstOrNull { it.seatIndex == authorizedSeatIndex }?.peerId
                ?.let { publishSeatViews(resendTo = setOf(it)) }
            return false
        }
        // The move is in: a replay that fails to save (a full disk, say) mustn't keep the Guest waiting.
        runCatching { recordDealReplayIfComplete(active.controller) }
            .onFailure { reportStorageFailure("Couldn't save this deal's replay", it) }
        _uiState.update { it.copy(tableTick = it.tableTick + 1) }
        afterMixedTableChange()
        notifyWebStateChanged()
        return true
    }

    private fun recordDealReplayIfComplete(controller: TableMatchController) {
        countFinishedMatch(controller)
        if (controller.isDealComplete() && !controller.isSeatViewMirror) {
            // Replay storage is best-effort: never abort move completion, table refresh, or
            // browser notifications if the replay archive cannot be read or written.
            // Storage problems go to the storage notice, which the player sees and dismisses; the
            // invite notice is only a notification flag and the next import overwrites it.
            val saved = runCatching {
                val setAside = repository.appendDealReplay(controller.exportReplayRecord())
                setAside to repository.loadDealHistory()
            }
            saved.onSuccess { (setAside, history) ->
                val recovery = setAside.takeIf { it.isNotEmpty() }?.let { paths ->
                    "Your old deal replays couldn't be read, so they were kept in ${paths.joinToString(", ")} " +
                        "and a new replay list was started."
                }
                if (recovery != null) replayRecoveryNotice = recovery to setAside
                _uiState.update {
                    it.copy(dealHistory = history, storageNotice = recovery ?: it.storageNotice)
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(storageNotice = "Deal replay could not be saved: ${err.message ?: "storage error"}")
                }
            }
        }
    }

    private fun syncRoomState() {
        _uiState.update { it.copy(roomState = sessionCoordinator.roomState.value) }
    }

    fun playModeFor(kind: TransportChannelKind): PlayMode = kind.playMode

    private fun transportKindFor(playMode: PlayMode): TransportChannelKind = when (playMode) {
        PlayMode.LAN_TCP_P2P -> TransportChannelKind.LOCAL_LAN
        PlayMode.NEARBY_P2P -> TransportChannelKind.OFFLINE_NEARBY
        PlayMode.USB_DIRECT_P2P -> TransportChannelKind.USB_DIRECT
        PlayMode.BLUETOOTH_P2P -> TransportChannelKind.BLUETOOTH
        PlayMode.LOCAL_WEB_HOST -> TransportChannelKind.LOCAL_WEB_HOST
        PlayMode.SMS_MMS_RCS -> TransportChannelKind.SMS_MMS_RCS
        PlayMode.ULTRASONIC_AUDIO -> TransportChannelKind.ULTRASONIC_AUDIO
        else -> TransportChannelKind.INTERNET_WEBRTC
    }

    private fun mergeConnectedPeersIntoSeats(
        seats: List<Seat>,
        connectedPeers: Map<String, String>,
        startingChips: Long,
        reservedSeatIndices: Set<Int> = emptySet()
    ): List<Seat> {
        val claimed = sessionCoordinator.roomState.value.claimedSeats
        val assignedPeerIds = mutableSetOf<String>()
        val occupiedIndices = reservedSeatIndices.toMutableSet()
        val result = seats.toMutableList()

        // First assign any explicitly claimed seats (#60) that aren't already reserved
        for ((seatIdx, peerId) in claimed) {
            val name = connectedPeers[peerId] ?: continue
            if (seatIdx in result.indices && seatIdx !in occupiedIndices && assignedPeerIds.add(peerId)) {
                occupiedIndices += seatIdx
                result[seatIdx] = Seat(
                    seatIndex = seatIdx,
                    peerId = peerId,
                    displayName = name,
                    isAi = false,
                    playChips = startingChips
                )
            }
        }
        // Then fill remaining unreserved seats in order with unclaimed connected peers
        val remainingPeers = connectedPeers.entries.filter { it.key !in assignedPeerIds }
        var pIdx = 0
        for (idx in result.indices) {
            if (pIdx >= remainingPeers.size) break
            if (idx !in occupiedIndices) {
                val peer = remainingPeers[pIdx++]
                occupiedIndices += idx
                result[idx] = Seat(
                    seatIndex = idx,
                    peerId = peer.key,
                    displayName = peer.value,
                    isAi = false,
                    playChips = startingChips
                )
            }
        }
        return result
    }

    override fun onCleared() {
        super.onCleared()
        roomStateMirrorScope.cancel()
        offlineWebBuildCancel.set(true)
        offlineWebBuildScope.cancel()
        invalidatePendingHostAttempt()
        pendingJoinGen.incrementAndGet()
        stopLocalWebHost(appContext)
        NfcHcePayloadStore.clear()
        discoveryCoordinator?.stopDiscovery()
        sessionCoordinator.handOffBeforeLeaving()
        transportFactory?.stopActiveTransport()
        sessionCoordinator.leaveRoom()
    }
}

class AppViewModelFactory(private val context: Context) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val appCtx = context.applicationContext
        val permissionChecker = AndroidPermissionChecker(appCtx)
        val registry = DefaultFamilyRegistry.create()
        return AppViewModel(
            repository = LocalPersistenceRepository(appCtx),
            registry = registry,
            transportFactory = AndroidLiveTransportFactory(appCtx, permissionChecker),
            discoveryCoordinator = AndroidLobbyDiscoveryCoordinator(appCtx, permissionChecker, registry.allPresets().map { it.id }),
            permissionChecker = permissionChecker,
            appContext = appCtx
        ) as T
    }
}
