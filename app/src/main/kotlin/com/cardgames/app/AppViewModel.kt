package com.cardgames.app

import android.content.Context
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
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.protocol.MessageTurnCodec
import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.storage.DealReplayRecord
import com.cardgames.core.storage.LocalStatsSnapshot
import com.cardgames.core.storage.PausedMatchSnapshot
import com.cardgames.core.tutorial.TutorialSessionController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class HomeTab {
    PLAY,
    BROWSE,
    LOBBIES,
    PROFILE
}

enum class CatalogSortOrder {
    POPULAR,
    A_TO_Z,
    SHORTEST,
    EASIEST
}

data class BrowseFilterState(
    val searchQuery: String = "",
    val selectedFamilyId: String? = null,
    val selectedPlayerCount: String? = null,
    val selectedDuration: String? = null,
    val selectedDifficulty: String? = null,
    val selectedRegion: String? = null,
    val selectedMinAge: String? = null,
    val fitLobbyOnly: Boolean = false,
    val favoritesOnly: Boolean = false,
    val sortOrder: CatalogSortOrder = CatalogSortOrder.POPULAR
) {
    val facetFilterCount: Int
        get() = listOfNotNull(
            selectedFamilyId,
            selectedPlayerCount,
            selectedDuration,
            selectedDifficulty,
            selectedRegion,
            selectedMinAge
        ).size + (if (favoritesOnly) 1 else 0) + (if (fitLobbyOnly) 1 else 0)

    val hasActiveFilters: Boolean
        get() = facetFilterCount > 0 || searchQuery.isNotBlank()

    fun toRequiredFacets(): Map<String, Set<String>> = buildMap {
        selectedPlayerCount?.let { put(com.cardgames.core.catalog.CatalogFacets.PLAYER_COUNT, setOf(it)) }
        selectedDuration?.let { put(com.cardgames.core.catalog.CatalogFacets.SESSION_LENGTH, setOf(it)) }
        selectedDifficulty?.let { put(com.cardgames.core.catalog.CatalogFacets.DIFFICULTY, setOf(it)) }
        selectedRegion?.let { put(com.cardgames.core.catalog.CatalogFacets.REGION, setOf(it)) }
        selectedMinAge?.let { put(com.cardgames.core.catalog.CatalogFacets.MIN_AGE, setOf(it)) }
    }
}

sealed class AppScreen {
    object Home : AppScreen()
    object ProfileAndSettings : AppScreen()
    data class GlossaryIndex(val returnToLobby: Lobby? = null) : AppScreen()
    data class GlossaryDetail(val entryId: String, val returnToLobby: Lobby? = null) : AppScreen()
    data class Tutorial(val preset: PresetMetadata, val ruleset: Ruleset) : AppScreen()
    data class Lobby(
        val preset: PresetMetadata,
        val ruleset: Ruleset,
        val initialPlayMode: PlayMode? = null
    ) : AppScreen()
    data class ActiveTable(
        val controller: TableMatchController,
        val coachMode: Boolean = false,
        val recommendedOverlay: LearnerOverlayConfig? = null,
        val isNetworked: Boolean = false
    ) : AppScreen()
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
    val lastCallout: String? = null,
    val tableValidationMessage: String? = null,
    val pendingPauseEviction: PausedMatchSnapshot? = null,
    val roomState: MultiplayerRoomState = MultiplayerRoomState(),
    val pendingInviteNotice: String? = null,
    val showJoinDialog: Boolean = false,
    val joinInput: String = "",
    val joinTransportKind: TransportChannelKind = TransportChannelKind.INTERNET_WEBRTC,
    val joinError: String? = null,
    val joinAsSpectator: Boolean = false,
    val soloCoachHint: String? = null,
    // Extended multiplayer state (USB Direct, Local Wi-Fi Web Host, Direct LAN, Async Turn Sync)
    val webHostRunning: Boolean = false,
    val webHostUrl: String = "",
    val webHostUrls: List<String> = emptyList(),
    val webHostPin: String = "",
    val webHostPlayers: Map<Int, String> = emptyMap(),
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
    val permissionNotice: String? = null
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
}

/**
 * Android-backed [LiveTransportFactory] wiring [RemoteRelayTransport], [LanSocketTransport],
 * [NearbyConnectionsTransport], and [UsbDirectTransport] into [MultiplayerSessionCoordinator].
 */
class AndroidLiveTransportFactory(
    private val appContext: Context,
    private val permissionChecker: LocalDiscoveryPermissionChecker = AndroidPermissionChecker(appContext)
) : LiveTransportFactory {
    private var activeRelay: RemoteRelayTransport? = null
    private var activeLan: LanSocketTransport? = null
    private var activeNearby: NearbyConnectionsTransport? = null
    private var activeUsb: UsbDirectTransport? = null

    override fun activeLanBoundPort(): Int = activeLan?.localBoundPort ?: 0

    override fun hostTransport(
        kind: TransportChannelKind,
        profile: PlayerProfile,
        settings: NetworkSettings,
        starTopology: Boolean,
        maxPeers: Int,
        isPublic: Boolean,
        presetId: String?,
        onRoomReady: (roomCode: String?) -> Unit,
        onError: (String) -> Unit
    ): PeerTransport? {
        stopActiveTransport()
        val beaconLabel = LobbyBeaconCodec.encode(profile.displayName, presetId, maxPeers)
        return runCatching {
            when (kind) {
                TransportChannelKind.INTERNET_WEBRTC -> {
                    val relay = RemoteRelayTransport(
                        localPeerId = profile.publicKeyHex,
                        settings = settings,
                        localPrivateKeyHex = profile.privateKeyHex
                    )
                    activeRelay = relay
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
                    activeLan = lan
                    lan.startHosting(serviceLabel = beaconLabel, onStarted = { onRoomReady(null) }, onError = onError)
                    lan
                }
                TransportChannelKind.OFFLINE_NEARBY -> {
                    if (!permissionChecker.hasNearbyPermission()) {
                        onError("Bluetooth & Nearby Devices permission is required to host Offline Nearby.")
                        return null
                    }
                    val nearby = NearbyConnectionsTransport(appContext, profile.publicKeyHex, profile.displayName, starTopology)
                    activeNearby = nearby
                    nearby.startAdvertising(endpointLabel = beaconLabel, onError = onError)
                    onRoomReady(null)
                    nearby
                }
                TransportChannelKind.USB_DIRECT -> {
                    val usb = UsbDirectTransport(appContext, profile.publicKeyHex, profile.displayName)
                    activeUsb = usb
                    usb.startHost(UsbDirectTransport.DEFAULT_USB_TCP_PORT, onError = onError)
                    onRoomReady(null)
                    usb
                }
                TransportChannelKind.LOCAL_WEB_HOST,
                TransportChannelKind.SMS_MMS_RCS,
                TransportChannelKind.UHF_RADIO -> {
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
                    activeRelay = relay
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
                    val lan = LanSocketTransport(appContext, profile.publicKeyHex, profile.displayName, profile.privateKeyHex)
                    activeLan = lan
                    lan.startDiscovery(
                        onLobbyFound = { lobby ->
                            lan.connectToHost(lobby.host.hostAddress ?: return@startDiscovery, lobby.port, onError)
                            onJoined(null)
                        },
                        onError = onError
                    )
                    lan
                }
                TransportChannelKind.OFFLINE_NEARBY -> {
                    if (!permissionChecker.hasNearbyPermission()) {
                        onError("Bluetooth & Nearby Devices permission is required to scan Nearby Offline.")
                        return null
                    }
                    val nearby = NearbyConnectionsTransport(appContext, profile.publicKeyHex, profile.displayName)
                    activeNearby = nearby
                    nearby.startDiscovery(
                        onEndpointFound = { endpointId, _ ->
                            nearby.requestConnection(endpointId, onError)
                            onJoined(endpointId)
                        },
                        onError = onError
                    )
                    nearby
                }
                TransportChannelKind.USB_DIRECT -> {
                    val usb = UsbDirectTransport(appContext, profile.publicKeyHex, profile.displayName, roomCode = roomCode)
                    activeUsb = usb
                    val hostIp = UsbDirectTransport.detectUsbInterfaceIp() ?: "127.0.0.1"
                    usb.connectToHost(hostIp, UsbDirectTransport.DEFAULT_USB_TCP_PORT, onConnected = onJoined, onError = onError)
                    usb
                }
                TransportChannelKind.LOCAL_WEB_HOST,
                TransportChannelKind.SMS_MMS_RCS,
                TransportChannelKind.UHF_RADIO -> null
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
            activeLan = lan
            lan.connectToHost(hostIp.trim(), port, onError = onError)
            onJoined(null)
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
            activeUsb = usb
            val bound = usb.startHost(port, onError = onError)
            if (bound <= 0) return null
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
            activeUsb = usb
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
                    activeLan = lan
                    lan.connectToHost(host, port, onError)
                    onJoined(null)
                    lan
                }
                TransportChannelKind.OFFLINE_NEARBY -> {
                    if (!permissionChecker.hasNearbyPermission()) {
                        onError("Bluetooth & Nearby Devices permission is required to join Nearby Offline.")
                        return null
                    }
                    val endpointId = lobby.nearbyEndpointId ?: return null
                    val nearby = NearbyConnectionsTransport(appContext, profile.publicKeyHex, profile.displayName)
                    activeNearby = nearby
                    nearby.requestConnection(endpointId, onError)
                    onJoined(endpointId)
                    nearby
                }
                TransportChannelKind.USB_DIRECT -> {
                    val host = lobby.lanHost ?: UsbDirectTransport.detectUsbInterfaceIp() ?: "127.0.0.1"
                    val port = lobby.lanPort ?: UsbDirectTransport.DEFAULT_USB_TCP_PORT
                    connectDirectUsb(host, port, profile, lobby.roomCode ?: "USBDIR", onJoined = onJoined, onError = onError)
                }
                TransportChannelKind.LOCAL_WEB_HOST,
                TransportChannelKind.SMS_MMS_RCS,
                TransportChannelKind.UHF_RADIO -> null
            }
        }.onFailure { err ->
            onError(err.message ?: "Unable to connect to ${lobby.hostName}")
        }.getOrNull()
    }

    override fun stopActiveTransport() {
        runCatching { activeRelay?.closeAll() }
        runCatching { activeLan?.stopAll() }
        runCatching { activeNearby?.stopAll() }
        runCatching { activeUsb?.stop() }
        activeRelay = null
        activeLan = null
        activeNearby = null
        activeUsb = null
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
    private val permissionChecker: LocalDiscoveryPermissionChecker? = null
) : ViewModel() {

    private val initialProfile = repository.loadOrCreateProfile()
    private val seedRng = SecureRandom()
    private val webStateVersion = AtomicLong(1L)
    private val browserTokenToSeat = ConcurrentHashMap<String, Pair<Int, String>>()
    private var localWebHostServer: LocalWebHostServer? = null
    private var activeLobbySeatCount: Int = 4

    val sessionCoordinator: MultiplayerSessionCoordinator = MultiplayerSessionCoordinator(
        profile = initialProfile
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
            networkSettings = repository.loadNetworkSettings()
        )
    )
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    init {
        sessionCoordinator.onLobbySynced = { sync -> handleIncomingLobbySync(sync) }
        sessionCoordinator.onRemoteSeatMove = { matchId, _, encoded -> handleRemoteSeatMove(matchId, encoded) }
        sessionCoordinator.onRulesPreviewReceived = { preview -> handleIncomingRulesPreview(preview) }
        sessionCoordinator.onResyncRequested = { fromPeerId, req -> handleIncomingResyncRequest(fromPeerId, req) }
        sessionCoordinator.onResyncStateReceived = { resync -> handleIncomingResyncState(resync) }
        sessionCoordinator.onBotTakeoverReceived = { takeover -> handleIncomingBotTakeover(takeover) }
        sessionCoordinator.onRuleProposalApproved = { key, value -> handleApprovedHouseRuleProposal(key, value) }
        sessionCoordinator.onAutoResyncNeeded = { syncRoomState() }
        sessionCoordinator.onHostMigrated = { _, _ -> syncRoomState() }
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

    fun navigateHome(tab: HomeTab? = null) {
        val nextTab = tab ?: _uiState.value.activeTab
        _uiState.update {
            it.copy(
                screen = AppScreen.Home,
                activeTab = nextTab,
                selectedCardIds = emptySet(),
                lastCallout = null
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
        return checker.hasWifiDiscoveryPermission() || checker.hasNearbyPermission()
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

    fun refreshLobbyDiscovery() {
        val state = _uiState.value
        if (!hasAnyLocalScanPermission()) {
            refreshInternetRoomsOnly("Wi-Fi & Bluetooth discovery permissions are required to scan for nearby tables.")
            return
        }
        _uiState.update { it.copy(isScanningLobbies = true, permissionNotice = null) }
        discoveryCoordinator?.startDiscovery(state.profile, state.networkSettings, discoveryListener)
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
                    TransportChannelKind.OFFLINE_NEARBY to "Permission required"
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
                    TransportChannelKind.OFFLINE_NEARBY to "Auto-scan off • Tap Scan"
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
        val state = _uiState.value
        val preset = lobby.presetId?.let { registry.getPreset(it) }
            ?: registry.getPreset("spades")
            ?: registry.allPresets().first()
        val roomLabel = lobby.roomCode ?: lobby.hostName.take(6).uppercase().ifBlank { "LOCAL" }
        val liveTransport = transportFactory?.connectToDiscoveredLobby(
            lobby = lobby,
            profile = state.profile,
            settings = state.networkSettings,
            onJoined = { hostPeerId ->
                sessionCoordinator.joinRoom(
                    roomLabel,
                    hostPeerId = hostPeerId,
                    transportKind = lobby.channel,
                    asSpectator = asSpectator
                )
                syncRoomState()
            },
            onError = { err ->
                sessionCoordinator.reportError("${lobby.hostName}: $err")
                syncRoomState()
            }
        )
        if (liveTransport != null) {
            sessionCoordinator.attachTransport(liveTransport, lobby.channel)
        }
        sessionCoordinator.joinRoom(roomLabel, transportKind = lobby.channel, asSpectator = asSpectator)
        val playMode = playModeFor(lobby.channel)
        val loc = state.effectiveLocale.code
        val localizedPresetName = CatalogLocalizationRegistry.resolvePreset(preset.id, loc)?.displayName ?: preset.displayName
        _uiState.update {
            it.copy(
                screen = AppScreen.Lobby(preset = preset, ruleset = preset.defaultRuleset, initialPlayMode = playMode),
                roomState = sessionCoordinator.roomState.value,
                pendingInviteNotice = GameplayLocalization.ui("connectedToNoticeFormat", loc, lobby.hostName, localizedPresetName)
            )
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
            it.copy(browseFilter = BrowseFilterState(sortOrder = it.browseFilter.sortOrder))
        }
    }

    fun openProfileAndSettings() {
        stopLobbyDiscovery()
        _uiState.update { it.copy(screen = AppScreen.Home, activeTab = HomeTab.PROFILE) }
    }

    fun openTutorial(preset: PresetMetadata, ruleset: Ruleset) {
        _uiState.update { it.copy(screen = AppScreen.Tutorial(preset, ruleset)) }
    }

    fun openLobby(preset: PresetMetadata, ruleset: Ruleset, initialPlayMode: PlayMode? = null) {
        _uiState.update { it.copy(screen = AppScreen.Lobby(preset, ruleset, initialPlayMode)) }
    }

    fun openGlossary(returnToLobby: AppScreen.Lobby? = null) {
        _uiState.update { it.copy(screen = AppScreen.GlossaryIndex(returnToLobby)) }
    }

    fun openGlossaryEntry(entryId: String, returnToLobby: AppScreen.Lobby? = null) {
        _uiState.update { it.copy(screen = AppScreen.GlossaryDetail(entryId, returnToLobby)) }
    }

    fun navigateBackFromGlossary(returnToLobby: AppScreen.Lobby? = null) {
        _uiState.update { it.copy(screen = returnToLobby ?: AppScreen.Home) }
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

    fun saveCustomRuleset(custom: Ruleset) {
        val updated = _uiState.value.savedRulesets.filterNot { it.id == custom.id } + custom
        repository.saveRulesets(updated)
        _uiState.update { it.copy(savedRulesets = updated) }
    }

    fun updateProfileName(newName: String) {
        val clean = BotIdentityCatalog.sanitizeHumanName(newName, fallback = "Player")
        val updated = _uiState.value.profile.copy(displayName = clean)
        repository.saveProfile(updated)
        sessionCoordinator.updateProfile(updated, resetSession = false)
        _uiState.update { it.copy(profile = updated, roomState = sessionCoordinator.roomState.value) }
    }

    /**
     * Rotates the local Ed25519 identity keypair while keeping the player's display name and avatar color,
     * preventing long-term cross-session peer correlation.
     */
    fun rotateIdentityKey() {
        val current = _uiState.value.profile
        transportFactory?.stopActiveTransport()
        val rotated = com.cardgames.core.crypto.Ed25519.createProfile(current.displayName)
            .copy(avatarColorHex = current.avatarColorHex)
        repository.saveProfile(rotated)
        sessionCoordinator.updateProfile(rotated, resetSession = true)
        _uiState.update {
            it.copy(
                profile = rotated,
                roomState = sessionCoordinator.roomState.value
            )
        }
    }

    /**
     * Permanently erases all locally stored stats, replays, custom rulesets, preferences, and secrets,
     * generating a fresh local identity keypair and clearing all in-memory session & turn artifacts.
     */
    fun eraseAllLocalData(context: Context? = null) {
        stopLobbyDiscovery()
        transportFactory?.stopActiveTransport()
        stopLocalWebHost(context)
        NfcHcePayloadStore.clear()
        context?.let { ctx -> runCatching { java.io.File(ctx.cacheDir, "turns").deleteRecursively() } }
        val freshProfile = repository.eraseAllLocalData()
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
                pendingInviteNotice = null,
                permissionNotice = null,
                selectedCardIds = emptySet(),
                lastCallout = null,
                tableValidationMessage = null,
                soloCoachHint = null,
                usbDirectIp = "",
                usbDirectStatus = "",
                activeLanHostDisplay = "",
                activeLanHostIp = "",
                activeLanHostPort = 0,
                activeSyncMode = null,
                lastTurnMessageCode = null,
                lastTurnShareText = null,
                pendingTurnSyncPrompt = false
            )
        }
    }

    fun updateUiPreferences(updated: UiPreferences) {
        repository.saveUiPreferences(updated)
        _uiState.update { it.copy(uiPrefs = updated) }
    }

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

    fun updateNetworkSettings(updated: NetworkSettings) {
        val prev = _uiState.value.networkSettings
        repository.saveNetworkSettings(updated)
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
                selectedCardIds = emptySet(),
                lastCallout = null
            )
        }
    }

    fun resumePausedMatch(paused: PausedMatchSnapshot) {
        val preset = registry.getPreset(paused.presetId) ?: return
        val rs = runCatching { RulesetCodec.fromShareCode(paused.rulesetCode) }.getOrDefault(preset.defaultRuleset)
        val profile = _uiState.value.profile
        val seatCount = preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
        val botNames = BotIdentityCatalog.generateBotNames((seatCount - 1).coerceAtLeast(0))
        val fallbackSeats = (0 until seatCount).map { idx ->
            if (idx == 0) Seat(0, profile.publicKeyHex, BotIdentityCatalog.sanitizeHumanName(profile.displayName, "Player"))
            else Seat(idx, "ai-$idx", botNames[idx - 1], isAi = true, aiDifficultyTier = 6, aiRunnerPeerId = profile.publicKeyHex)
        }
        val controller = TableMatchController.fromPausedSnapshot(paused, preset, rs, fallbackSeats)
            .also { it.localeTag = _uiState.value.effectiveLocale.code }
        _uiState.update {
            it.copy(
                screen = AppScreen.ActiveTable(controller = controller, isNetworked = false),
                tableTick = it.tableTick + 1,
                selectedCardIds = emptySet(),
                lastCallout = null
            )
        }
    }

    fun hostP2pRoom(
        preset: PresetMetadata,
        ruleset: Ruleset,
        playMode: PlayMode,
        expectedSeats: Int,
        isPublic: Boolean = false
    ) {
        activeLobbySeatCount = expectedSeats
        val kind = transportKindFor(playMode)
        val fairPlay = preset.fairPlayForSeatCount(expectedSeats)
        val starTopology = fairPlay == FairPlayMode.HOST_DEALT
        val state = _uiState.value
        val code = sessionCoordinator.hostRoom(
            preset = preset,
            ruleset = ruleset,
            expectedSeatCount = expectedSeats,
            transportKind = kind
        )
        val liveTransport = transportFactory?.hostTransport(
            kind = kind,
            profile = state.profile,
            settings = state.networkSettings,
            starTopology = starTopology,
            maxPeers = expectedSeats.coerceIn(2, 32),
            isPublic = isPublic,
            presetId = preset.id,
            onRoomReady = { serverRoomCode ->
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
                    val ip = UsbDirectTransport.detectUsbInterfaceIp() ?: "127.0.0.1"
                    _uiState.update {
                        it.copy(
                            usbDirectIp = ip,
                            usbDirectPort = UsbDirectTransport.DEFAULT_USB_TCP_PORT,
                            usbDirectStatus = "USB Direct hosting on $ip:${UsbDirectTransport.DEFAULT_USB_TCP_PORT}"
                        )
                    }
                }
            },
            onError = { err ->
                sessionCoordinator.reportError("Room $code local fallback: $err")
                syncRoomState()
            }
        )
        if (liveTransport != null) {
            sessionCoordinator.attachTransport(liveTransport, kind)
        }
        syncRoomState()
        notifyWebStateChanged()
    }

    fun leaveP2pRoom() {
        transportFactory?.stopActiveTransport()
        sessionCoordinator.leaveRoom()
        _uiState.update {
            it.copy(
                activeLanHostDisplay = "",
                activeLanHostIp = "",
                activeLanHostPort = 0,
                usbDirectStatus = ""
            )
        }
        syncRoomState()
        notifyWebStateChanged()
    }

    fun startMatch(preset: PresetMetadata, ruleset: Ruleset, playMode: PlayMode, seats: List<Seat>) {
        val matchId = "mcg-${UUID.randomUUID().toString().take(8)}"
        val isNetworked = playMode.isLiveNetworked
        val isAsync = playMode.isAsyncTurnExchange
        // Merge connected P2P peers AND joined Local Web Host browser players into human seats
        val connectedWithWeb = linkedMapOf<String, String>()
        if (isNetworked) {
            connectedWithWeb.putAll(sessionCoordinator.roomState.value.connectedPeers)
        }
        val baseMergedSeats = if (isNetworked && connectedWithWeb.size > 1) {
            mergeConnectedPeersIntoSeats(seats, connectedWithWeb, ruleset.startingPlayChips)
        } else {
            seats
        }
        val webPlayers = _uiState.value.webHostPlayers
        val mergedSeats = if (webPlayers.isNotEmpty()) {
            baseMergedSeats.map { s ->
                val webName = webPlayers[s.seatIndex]
                if (webName != null && s.seatIndex > 0) {
                    s.copy(peerId = "web-seat-${s.seatIndex}", displayName = webName, isAi = false)
                } else s
            }
        } else {
            baseMergedSeats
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
        if (isNetworked && sessionCoordinator.roomState.value.isActive) {
            sessionCoordinator.broadcastLobbyStart(
                matchId = matchId,
                preset = preset,
                ruleset = ruleset,
                seats = finalSeats,
                initialDealSeed = initialSeed
            )
            syncRoomState()
        }
        _uiState.update {
            it.copy(
                screen = AppScreen.ActiveTable(controller = controller, isNetworked = isNetworked),
                activeSyncMode = effectivePlayMode,
                tableTick = it.tableTick + 1,
                selectedCardIds = emptySet(),
                lastCallout = null,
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

    /**
     * Resolves which [Seat.seatIndex] belongs to the local device for [controller].
     * Ensures guests on seats 1..N view and play their own hand instead of seat 0.
     */
    fun localSeatIndexFor(controller: TableMatchController): Int {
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

    companion object {
        const val MAX_PAUSED_MATCHES = 12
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
        val active = _uiState.value.screen as? AppScreen.ActiveTable
        if (active != null) {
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
        }
        _uiState.update { st ->
            val next = if (card.id in st.selectedCardIds) st.selectedCardIds - card.id else st.selectedCardIds + card.id
            st.copy(selectedCardIds = next, tableValidationMessage = null)
        }
    }

    fun playSelectedCards(): Boolean {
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
        if (snap.isSpectatorView) return false
        val chosen = snap.handCards.filter { it.id in _uiState.value.selectedCardIds }
        val result = controller.playSelectedCardsWithResult(snap.viewingSeatIndex, chosen)
        if (result.accepted) {
            val awaitingWildChoice = controller.snapshot(defaultViewerSeat = localSeat, localeTag = loc)
                .actionButtons.any { it.id.startsWith("WILD_SUIT:") }
            if (active.isNetworked && !awaitingWildChoice) {
                val encoded = "PLAY:${snap.viewingSeatIndex}:${chosen.joinToString(",") { it.id.toString() }}"
                sessionCoordinator.broadcastMove(controller.matchId, snap.viewingSeatIndex, encoded)
            }
            recordDealReplayIfComplete(controller)
            val summary = "${_uiState.value.profile.displayName} played ${chosen.joinToString(" ") { it.displayName }}"
            onLocalMoveCompleted(controller, summary, promptAsync = !awaitingWildChoice)
        } else {
            _uiState.update {
                it.copy(tableValidationMessage = result.reason ?: GameplayLocalization.hint("moveNotLegal", loc))
            }
        }
        return result.accepted
    }

    fun triggerTableAction(actionId: String): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        val localSeat = localSeatIndexFor(active.controller)
        return triggerSeatAction(localSeat, actionId)
    }

    fun triggerSeatAction(seatIndex: Int, actionId: String): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        val controller = active.controller
        val effectiveActionId = if (actionId == "NEXT_DEAL" && (active.isNetworked || (_uiState.value.activeSyncMode?.isMultiDevice == true))) {
            "NEXT_DEAL:${nextNonZeroSeed()}"
        } else {
            actionId
        }
        val ok = controller.triggerAction(seatIndex, effectiveActionId)
        if (ok) {
            if (active.isNetworked) {
                val encoded = "ACT:$seatIndex:$effectiveActionId"
                sessionCoordinator.broadcastMove(controller.matchId, seatIndex, encoded)
            }
            recordDealReplayIfComplete(controller)
            val label = if (effectiveActionId.startsWith("NEXT_DEAL")) "Started Deal #${controller.dealNumber}" else "${_uiState.value.profile.displayName}: $actionId"
            onLocalMoveCompleted(controller, label, promptAsync = true)
        }
        return ok
    }

    fun playSeatCard(seatIndex: Int, card: Card): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        val controller = active.controller
        val loc = _uiState.value.effectiveLocale.code
        controller.localeTag = loc
        val result = controller.playSelectedCardsWithResult(seatIndex, listOf(card))
        if (result.accepted) {
            if (active.isNetworked) {
                sessionCoordinator.broadcastMove(controller.matchId, seatIndex, "PLAY:$seatIndex:${card.id}")
            }
            recordDealReplayIfComplete(controller)
            onLocalMoveCompleted(controller, "${_uiState.value.profile.displayName} played ${card.displayName}", promptAsync = true)
        } else {
            _uiState.update {
                it.copy(tableValidationMessage = result.reason ?: GameplayLocalization.hint("cardCannotPlay", loc))
            }
        }
        return result.accepted
    }

    fun stepAiTurnIfNeeded(): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        val controller = active.controller
        if (active.isNetworked) {
            val activeSeatIdx = controller.snapshot().activeSeatIndex
            val seat = controller.seats.firstOrNull { it.seatIndex == activeSeatIdx }
            val myPeerId = _uiState.value.profile.publicKeyHex
            val isHost = sessionCoordinator.roomState.value.isHost
            val runnerPeerId = seat?.aiRunnerPeerId ?: sessionCoordinator.roomState.value.hostPeerId
            val shouldRunHere = when {
                runnerPeerId == myPeerId -> true
                runnerPeerId.isBlank() && isHost -> true
                !sessionCoordinator.roomState.value.isActive -> true
                else -> false
            }
            if (!shouldRunHere) return false
        }
        val beforeCount = controller.currentActionHistory().size
        val ok = controller.stepAiTurnIfNeeded()
        if (ok) {
            if (active.isNetworked) {
                val history = controller.currentActionHistory()
                for (i in beforeCount until history.size) {
                    val entry = history[i]
                    val seatIdx = entry.split(":").getOrNull(1)?.toIntOrNull() ?: 0
                    sessionCoordinator.broadcastMove(controller.matchId, seatIdx, entry)
                }
            }
            recordDealReplayIfComplete(controller)
            _uiState.update { it.copy(tableTick = it.tableTick + 1) }
            notifyWebStateChanged()
        }
        return ok
    }

    private fun onLocalMoveCompleted(controller: TableMatchController, summary: String, promptAsync: Boolean) {
        val syncMode = _uiState.value.activeSyncMode ?: controller.playMode
        _uiState.update {
            it.copy(
                selectedCardIds = emptySet(),
                tableValidationMessage = null,
                tableTick = it.tableTick + 1
            )
        }
        if (syncMode.isAsyncTurnExchange) {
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
            _uiState.update { it.copy(selectedCardIds = emptySet(), tableValidationMessage = null, tableTick = it.tableTick + 1) }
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

    /** Toggles AFK Bot Takeover for the local human seat during an active match (Issues #54, #59). */
    fun toggleAfkBotTakeover() {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val controller = active.controller
        val localSeat = controller.seats.firstOrNull { it.peerId == _uiState.value.profile.publicKeyHex }?.seatIndex ?: 0
        val nowHolding = localSeat !in controller.botHeldSeats
        controller.setSeatBotTakeover(localSeat, nowHolding)
        if (active.isNetworked) {
            sessionCoordinator.broadcastBotTakeover(controller.matchId, localSeat, nowHolding)
            syncRoomState()
        }
        _uiState.update { it.copy(tableTick = it.tableTick + 1) }
    }

    /** Triggers safe auto-play when the turn countdown timer reaches 0 (Issue #54). */
    fun triggerTurnTimeoutAutoPlay(): Boolean {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return false
        val controller = active.controller
        val seatIdx = controller.snapshot().activeSeatIndex
        val ok = controller.autoPlayForTimeout(seatIdx)
        if (ok) {
            recordDealReplayIfComplete(controller)
            _uiState.update { it.copy(selectedCardIds = emptySet(), tableTick = it.tableTick + 1) }
        }
        return ok
    }

    /** Escalates Poker blinds by 2× when the blind-escalation interval elapses (Issue #54). */
    fun escalateBlindsIfDue(): Long? {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return null
        val newBet = active.controller.escalateBlinds()
        if (newBet != null) {
            _uiState.update { it.copy(tableTick = it.tableTick + 1) }
        }
        return newBet
    }

    /** Requests a live on-demand tactical hint in Solo AI matches (Issue #58). */
    fun requestSoloCoachHint() {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val loc = _uiState.value.effectiveLocale.code
        val snap = active.controller.snapshot(defaultViewerSeat = localSeatIndexFor(active.controller), localeTag = loc)
        val hint = TutorialSessionController.generateLiveCoachHint(snap)
        _uiState.update { it.copy(soloCoachHint = hint) }
    }

    fun dismissSoloCoachHint() {
        _uiState.update { it.copy(soloCoachHint = null) }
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
            val updated = active.controller.ruleset.withHouseRule(key, value)
            active.controller.applyUpdatedRulesetForNextDeal(updated)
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

    /** Post-match 'Switch Game (Keep Room)' flow: returns host & peers to Lobby with new preset while keeping P2P room open (Issue #58). */
    fun switchGameKeepingRoom(preset: PresetMetadata, ruleset: Ruleset = preset.defaultRuleset) {
        val room = sessionCoordinator.roomState.value
        val active = _uiState.value.screen as? AppScreen.ActiveTable
        if (active != null && (active.controller.dealNumber > 1 || active.controller.isDealComplete())) {
            val myScore = active.controller.cumulativeScores[0] ?: 0
            val maxOther = active.controller.cumulativeScores.filterKeys { it != 0 }.values.maxOrNull() ?: 0
            repository.recordMatchOutcome(
                familyId = active.controller.ruleset.familyId,
                presetId = active.controller.ruleset.presetId,
                opponentPeerKeys = active.controller.seats.filter { it.seatIndex != 0 }.map { it.peerId },
                localWon = myScore >= maxOther,
                dealsPlayed = active.controller.dealNumber,
                highlightScoreOrPot = myScore.toLong()
            )
        }
        val playMode = if (room.isActive) {
            playModeFor(room.transportKind)
        } else {
            active?.controller?.playMode ?: PlayMode.SOLO_AI
        }
        if (room.isActive && room.isHost) {
            val seatCount = (preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers)
                .coerceAtLeast(room.connectedPeers.size.coerceIn(preset.minPlayers, preset.maxPlayers))
            sessionCoordinator.broadcastRulesPreview(preset.id, ruleset, seatCount)
        }
        _uiState.update {
            it.copy(
                stats = repository.loadStats(),
                screen = AppScreen.Lobby(preset = preset, ruleset = ruleset, initialPlayMode = playMode),
                roomState = sessionCoordinator.roomState.value,
                selectedCardIds = emptySet(),
                lastCallout = null,
                soloCoachHint = null,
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

    fun emitCallout(text: String) {
        val name = _uiState.value.profile.displayName
        _uiState.update { it.copy(lastCallout = "$name: \"$text\"") }
    }

    fun deletePausedMatch(matchId: String) {
        repository.removePausedMatch(matchId)
        _uiState.update { it.copy(pausedMatches = repository.loadPausedMatches()) }
    }

    fun pauseAndExitTable() {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val controller = active.controller
        val snapshot = controller.exportPausedSnapshot()
        val existing = repository.loadPausedMatches()
        val alreadySaved = existing.any { it.matchId == snapshot.matchId }
        if (!alreadySaved && existing.size >= MAX_PAUSED_MATCHES) {
            // Warn player before evicting any unfinished saved match
            _uiState.update { it.copy(pendingPauseEviction = snapshot) }
            return
        }
        repository.savePausedMatch(snapshot)
        finishExitingActiveTable(active)
    }

    /**
     * Quietly persists the active match when the app moves to the background (e.g. Activity onStop),
     * ensuring 1-human Solo and multiplayer tables can always be resumed even if the OS stops the app.
     */
    fun autoSaveActiveMatchIfNeeded() {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val snapshot = active.controller.exportPausedSnapshot()
        val existing = repository.loadPausedMatches()
        val alreadySaved = existing.any { it.matchId == snapshot.matchId }
        if (alreadySaved || existing.size < MAX_PAUSED_MATCHES) {
            repository.savePausedMatch(snapshot)
            _uiState.update { it.copy(pausedMatches = repository.loadPausedMatches()) }
        }
    }

    fun confirmPauseWithEviction(evictMatchId: String?) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val pending = _uiState.value.pendingPauseEviction
        if (evictMatchId != null) {
            repository.removePausedMatch(evictMatchId)
        }
        if (pending != null && evictMatchId != null) {
            repository.savePausedMatch(pending)
        }
        _uiState.update { it.copy(pendingPauseEviction = null) }
        finishExitingActiveTable(active)
    }

    fun cancelPauseEviction() {
        _uiState.update { it.copy(pendingPauseEviction = null) }
    }

    private fun finishExitingActiveTable(active: AppScreen.ActiveTable) {
        val controller = active.controller
        if (controller.dealNumber > 1 || controller.isDealComplete()) {
            val myScore = controller.cumulativeScores[0] ?: 0
            val maxOther = controller.cumulativeScores.filterKeys { it != 0 }.values.maxOrNull() ?: 0
            repository.recordMatchOutcome(
                familyId = controller.ruleset.familyId,
                presetId = controller.ruleset.presetId,
                opponentPeerKeys = controller.seats.filter { it.seatIndex != 0 }.map { it.peerId },
                localWon = myScore >= maxOther,
                dealsPlayed = controller.dealNumber,
                highlightScoreOrPot = myScore.toLong()
            )
        }
        if (active.isNetworked) {
            leaveP2pRoom()
        }
        _uiState.update {
            it.copy(
                pausedMatches = repository.loadPausedMatches(),
                stats = repository.loadStats(),
                screen = AppScreen.Home,
                selectedCardIds = emptySet(),
                lastCallout = null,
                tableValidationMessage = null,
                pendingPauseEviction = null
            )
        }
    }

    // --- Join Dialog & Deep-Link / QR Invites (Issue #16) ---

    fun openJoinDialog() {
        _uiState.update { it.copy(showJoinDialog = true, joinError = null) }
    }

    fun dismissJoinDialog() {
        _uiState.update { it.copy(showJoinDialog = false, joinError = null) }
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

        // 1. Universal turn code / join invite / deep link / IP:port intake
        if (MessageTurnCodec.extractCode(raw) != null ||
            JoinInviteCodec.extractCode(raw) != null ||
            raw.startsWith("${InviteLinkCodec.SCHEME}://", ignoreCase = true)
        ) {
            val handled = handleIncomingRawPayload(raw, asSpectator = asSpectator) != null
            if (handled) {
                _uiState.update { it.copy(showJoinDialog = false, joinInput = "", joinError = null, joinAsSpectator = false) }
            } else {
                _uiState.update { it.copy(joinError = GameplayLocalization.ui("invalidInviteError", loc)) }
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
                    joinUsbDirectHost(hostIp, port)
                    _uiState.update { it.copy(showJoinDialog = false, joinInput = "", joinError = null, joinAsSpectator = false) }
                    return true
                } else if (port in 1..65535) {
                    joinLanDirectHost(hostIp, port)
                    _uiState.update { it.copy(showJoinDialog = false, joinInput = "", joinError = null, joinAsSpectator = false) }
                    return true
                }
            }
        }

        // 3. Standard 6-character room code
        val cleanCode = raw.uppercase().filter { it.isLetterOrDigit() }
        if (cleanCode.length != 6) {
            _uiState.update { it.copy(joinError = AppStringsCatalog.forLocale(loc).joinPrompt) }
            return false
        }
        joinRoomByPayload(
            payload = InviteLinkPayload(roomCode = cleanCode),
            transportKind = selectedKind,
            asSpectator = asSpectator
        )
        _uiState.update { it.copy(showJoinDialog = false, joinInput = "", joinError = null, joinAsSpectator = false) }
        return true
    }

    fun handleIncomingInviteUri(uri: String, asSpectator: Boolean = false): Boolean {
        return handleIncomingRawPayload(uri, asSpectator = asSpectator) != null
    }

    /**
     * Universal payload router for QR scans, NFC taps, UHF acoustic packets, deep links
     * (`mcg://join?...`, `mcg://turn?...`), Android `ACTION_SEND` shared text, or pasted codes.
     * Returns a user-facing status notice if handled, or null if unrecognized.
     */
    fun handleIncomingRawPayload(
        raw: String,
        viaUhf: Boolean = false,
        asSpectator: Boolean = false
    ): String? {
        if (raw.length > 65_536) return null
        val text = raw.trim()
        if (text.isEmpty()) return null

        // 1. Async Turn Sync packet (`MCGT1:...` or `mcg://turn?data=MCGT1:...`)
        if (MessageTurnCodec.extractCode(text) != null) {
            val targetMode = if (viaUhf) PlayMode.UHF_RADIO else PlayMode.SMS_MMS_RCS
            return importTurnCode(text, targetMode = targetMode)
        }

        // 2. Universal multi-channel Join Invite (`MCGJ2:...` or `mcg://join?data=MCGJ2:...`)
        if (JoinInviteCodec.extractCode(text) != null) {
            val invite = runCatching { JoinInviteCodec.decode(text) }.getOrNull() ?: return null
            return applyJoinInvite(invite, asSpectator = asSpectator)
        }

        // 3. Classic InviteLinkCodec URI (`mcg://join?room=...` or `mcg://join?pb=...`)
        InviteLinkCodec.decode(text)?.let { payload ->
            joinRoomByPayload(payload, _uiState.value.joinTransportKind, asSpectator = asSpectator)
            return "Joined Room ${payload.roomCode}"
        }

        // 4. Direct HTTP URL for Local Wi-Fi Web Host (restricted strictly to RFC 1918 LAN / loopback hosts)
        if (isLocalLanWebHostUrl(text)) {
            _uiState.update { it.copy(pendingInviteNotice = "Open local table in browser: $text") }
            return "Open local table in browser: $text"
        }

        // 5. Bare 6-character room code
        val clean = text.uppercase().filter { it.isLetterOrDigit() }
        if (clean.length == 6) {
            joinRoomByPayload(InviteLinkPayload(roomCode = clean), TransportChannelKind.INTERNET_WEBRTC, asSpectator = asSpectator)
            return "Joined Room $clean"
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
        val syncMode = st.activeSyncMode
            ?: activeTable?.controller?.playMode
            ?: lobby?.initialPlayMode
            ?: playModeFor(st.roomState.transportKind)

        val channel = when {
            st.webHostRunning && st.webHostUrl.isNotBlank() -> JoinInviteCodec.JoinChannel.LOCAL_WEB_HOST
            syncMode == PlayMode.USB_DIRECT_P2P -> JoinInviteCodec.JoinChannel.USB_DIRECT
            syncMode == PlayMode.LAN_TCP_P2P -> JoinInviteCodec.JoinChannel.LOCAL_LAN
            syncMode == PlayMode.NEARBY_P2P -> JoinInviteCodec.JoinChannel.OFFLINE_NEARBY
            syncMode == PlayMode.SMS_MMS_RCS -> JoinInviteCodec.JoinChannel.SMS_MMS_RCS
            syncMode == PlayMode.UHF_RADIO -> JoinInviteCodec.JoinChannel.UHF_RADIO
            else -> JoinInviteCodec.JoinChannel.INTERNET_WEBRTC
        }

        val lanHost = when (channel) {
            JoinInviteCodec.JoinChannel.LOCAL_LAN ->
                st.activeLanHostIp.ifBlank { LanSocketTransport.resolveLocalIpv4Address().orEmpty() }
            JoinInviteCodec.JoinChannel.USB_DIRECT ->
                st.usbDirectIp.ifBlank { UsbDirectTransport.detectUsbInterfaceIp() ?: "127.0.0.1" }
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

    fun buildJoinInviteCode(): String = JoinInviteCodec.encode(buildJoinInviteForCurrentLobby())

    fun buildJoinInviteDeepLink(): String = JoinInviteCodec.buildDeepLink(buildJoinInviteCode())

    /** Applies a decoded [JoinInviteCodec.JoinInvite] received via QR, NFC, UHF, deep link, or share sheet. */
    fun applyJoinInvite(invite: JoinInviteCodec.JoinInvite, asSpectator: Boolean = false): String? {
        // If invite carries an inline turn packet, apply it immediately!
        if (invite.turnCode.isNotBlank()) {
            val target = if (invite.channel == JoinInviteCodec.JoinChannel.UHF_RADIO) PlayMode.UHF_RADIO else PlayMode.SMS_MMS_RCS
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
                    joinRoomByPayload(
                        InviteLinkPayload(roomCode = code, presetId = preset.id, rulesetCode = invite.rulesetCode.ifBlank { null }),
                        TransportChannelKind.INTERNET_WEBRTC,
                        asSpectator = asSpectator
                    )
                    "Joining Internet Room $code"
                } else null
            }
            JoinInviteCodec.JoinChannel.LOCAL_LAN -> {
                if (invite.lanHost.isNotBlank() && invite.lanPort in 1..65535) {
                    if (!LocalWebHostServer.isAllowedLocalHostHeader(invite.lanHost)) {
                        _uiState.update { it.copy(pendingInviteNotice = "Rejected non-local LAN invite host") }
                        return null
                    }
                    joinLanDirectHost(invite.lanHost, invite.lanPort, preset = preset, ruleset = ruleset, asSpectator = asSpectator)
                    "Connecting to LAN host ${invite.lanHost}:${invite.lanPort}"
                } else {
                    joinRoomByPayload(
                        InviteLinkPayload(roomCode = invite.roomCode.ifBlank { "LAN001" }, presetId = preset.id),
                        TransportChannelKind.LOCAL_LAN,
                        asSpectator = asSpectator
                    )
                    "Scanning LAN for ${invite.hostName.ifBlank { "host" }}"
                }
            }
            JoinInviteCodec.JoinChannel.USB_DIRECT -> {
                if (invite.lanHost.isNotBlank() && !LocalWebHostServer.isAllowedLocalHostHeader(invite.lanHost)) {
                    _uiState.update { it.copy(pendingInviteNotice = "Rejected non-local USB invite host") }
                    return null
                }
                val hostIp = invite.lanHost.ifBlank { UsbDirectTransport.detectUsbInterfaceIp() ?: "127.0.0.1" }
                val port = invite.lanPort.takeIf { it in 1..65535 } ?: UsbDirectTransport.DEFAULT_USB_TCP_PORT
                joinUsbDirectHost(hostIp, port, preset = preset, ruleset = ruleset, asSpectator = asSpectator)
                "Connecting over USB to $hostIp:$port"
            }
            JoinInviteCodec.JoinChannel.OFFLINE_NEARBY -> {
                joinRoomByPayload(
                    InviteLinkPayload(roomCode = invite.roomCode.ifBlank { "NRBY01" }, presetId = preset.id),
                    TransportChannelKind.OFFLINE_NEARBY,
                    asSpectator = asSpectator
                )
                "Scanning Nearby Offline for ${invite.hostName.ifBlank { "host" }}"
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
                _uiState.update {
                    it.copy(
                        screen = AppScreen.Lobby(preset = preset, ruleset = ruleset, initialPlayMode = PlayMode.SMS_MMS_RCS),
                        pendingInviteNotice = "Ready for turn-by-turn ${preset.displayName} with ${invite.hostName.ifBlank { "opponent" }}"
                    )
                }
                "Opened ${preset.displayName} turn-by-turn lobby"
            }
            JoinInviteCodec.JoinChannel.UHF_RADIO -> {
                _uiState.update {
                    it.copy(
                        screen = AppScreen.Lobby(preset = preset, ruleset = ruleset, initialPlayMode = PlayMode.UHF_RADIO),
                        pendingInviteNotice = "Ready for Audio / UHF ${preset.displayName} with ${invite.hostName.ifBlank { "opponent" }}"
                    )
                }
                "Opened ${preset.displayName} Audio / UHF lobby"
            }
        }
    }

    // --- Direct USB Cable & Direct LAN Host / Join ---

    fun startUsbDirectHost(port: Int = UsbDirectTransport.DEFAULT_USB_TCP_PORT) {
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
        val ip = UsbDirectTransport.detectUsbInterfaceIp() ?: "127.0.0.1"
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
                    initialResync = activeTable.controller.exportResyncState(sessionCoordinator.roomState.value.spectators)
                )
            } else {
                sessionCoordinator.attachTransport(result.first, TransportChannelKind.USB_DIRECT)
            }
        }
        _uiState.update {
            it.copy(
                usbDirectIp = ip,
                usbDirectPort = boundPort,
                usbDirectStatus = "USB Direct hosting on $ip:$boundPort",
                roomState = sessionCoordinator.roomState.value
            )
        }
    }

    fun joinUsbDirectHost(
        hostIp: String,
        port: Int = UsbDirectTransport.DEFAULT_USB_TCP_PORT,
        preset: PresetMetadata? = null,
        ruleset: Ruleset? = null,
        asSpectator: Boolean = false
    ) {
        val cleanHost = hostIp.trim()
        if (!LocalWebHostServer.isAllowedLocalHostHeader(cleanHost) || port !in 1..65535) {
            _uiState.update { it.copy(pendingInviteNotice = "Rejected non-local USB host or invalid port") }
            return
        }
        val st = _uiState.value
        val activeTable = st.screen as? AppScreen.ActiveTable
        val roomCode = st.roomState.roomCode.ifBlank { "USBDIR" }
        val liveTransport = transportFactory?.connectDirectUsb(
            hostIp = cleanHost,
            port = port,
            profile = st.profile,
            roomCode = roomCode,
            onStatus = { status -> _uiState.update { it.copy(usbDirectStatus = status) } },
            onJoined = { hostPeerId ->
                sessionCoordinator.joinRoom(roomCode, hostPeerId = hostPeerId, transportKind = TransportChannelKind.USB_DIRECT, asSpectator = asSpectator)
                if (activeTable != null) {
                    sessionCoordinator.requestResync(activeTable.controller.matchId)
                }
                syncRoomState()
            },
            onError = { err ->
                sessionCoordinator.reportError(err)
                _uiState.update { it.copy(usbDirectStatus = err) }
                syncRoomState()
            }
        )
        if (liveTransport != null) {
            if (activeTable != null) {
                sessionCoordinator.switchLiveTransport(
                    newTransport = liveTransport,
                    kind = TransportChannelKind.USB_DIRECT,
                    isHost = false,
                    roomCode = roomCode,
                    statusMessage = "Connected over USB ($cleanHost:$port)"
                )
            } else {
                sessionCoordinator.attachTransport(liveTransport, TransportChannelKind.USB_DIRECT)
            }
        }
        sessionCoordinator.joinRoom(roomCode, transportKind = TransportChannelKind.USB_DIRECT, asSpectator = asSpectator)
        _uiState.update { cur ->
            val nextScreen = if (activeTable != null) {
                activeTable.copy(isNetworked = true)
            } else if (preset != null) {
                AppScreen.Lobby(preset = preset, ruleset = ruleset ?: preset.defaultRuleset, initialPlayMode = PlayMode.USB_DIRECT_P2P)
            } else cur.screen
            cur.copy(
                screen = nextScreen,
                activeSyncMode = if (activeTable != null) PlayMode.USB_DIRECT_P2P else cur.activeSyncMode,
                usbDirectIp = cleanHost,
                usbDirectPort = port,
                usbDirectStatus = "Connecting over USB to $cleanHost:$port…",
                roomState = sessionCoordinator.roomState.value
            )
        }
    }

    fun startLanDirectHost() {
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

        val liveTransport = transportFactory?.hostTransport(
            kind = TransportChannelKind.LOCAL_LAN,
            profile = st.profile,
            settings = st.networkSettings,
            starTopology = preset.fairPlayForSeatCount(seatCount) == FairPlayMode.HOST_DEALT,
            maxPeers = seatCount.coerceIn(2, 32),
            presetId = preset.id,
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
            },
            onError = { err ->
                sessionCoordinator.reportError(err)
                syncRoomState()
            }
        )
        if (liveTransport != null) {
            if (activeTable != null) {
                sessionCoordinator.updateActiveMatchContext(activeTable.controller.matchId, activeTable.controller.seats)
                sessionCoordinator.switchLiveTransport(
                    newTransport = liveTransport,
                    kind = TransportChannelKind.LOCAL_LAN,
                    isHost = true,
                    statusMessage = "Hosting Same Wi-Fi LAN",
                    initialResync = activeTable.controller.exportResyncState(sessionCoordinator.roomState.value.spectators)
                )
            } else {
                sessionCoordinator.hostRoom(preset, ruleset, seatCount, TransportChannelKind.LOCAL_LAN)
                sessionCoordinator.attachTransport(liveTransport, TransportChannelKind.LOCAL_LAN)
            }
        }
        syncRoomState()
    }

    fun joinLanDirectHost(
        hostIp: String,
        port: Int,
        preset: PresetMetadata? = null,
        ruleset: Ruleset? = null,
        asSpectator: Boolean = false
    ) {
        val cleanHost = hostIp.trim()
        if (!LocalWebHostServer.isAllowedLocalHostHeader(cleanHost) || port !in 1..65535) {
            _uiState.update { it.copy(pendingInviteNotice = "Rejected non-local LAN host or invalid port") }
            return
        }
        val st = _uiState.value
        val activeTable = st.screen as? AppScreen.ActiveTable
        val roomCode = st.roomState.roomCode.ifBlank { "LAN001" }
        val liveTransport = transportFactory?.connectDirectLan(
            hostIp = cleanHost,
            port = port,
            profile = st.profile,
            onJoined = { hostPeerId ->
                sessionCoordinator.joinRoom(roomCode, hostPeerId = hostPeerId, transportKind = TransportChannelKind.LOCAL_LAN, asSpectator = asSpectator)
                if (activeTable != null) {
                    sessionCoordinator.requestResync(activeTable.controller.matchId)
                }
                syncRoomState()
            },
            onError = { err ->
                sessionCoordinator.reportError(err)
                syncRoomState()
            }
        )
        if (liveTransport != null) {
            if (activeTable != null) {
                sessionCoordinator.switchLiveTransport(
                    newTransport = liveTransport,
                    kind = TransportChannelKind.LOCAL_LAN,
                    isHost = false,
                    roomCode = roomCode,
                    statusMessage = "Connected to LAN $hostIp:$port"
                )
            } else {
                sessionCoordinator.attachTransport(liveTransport, TransportChannelKind.LOCAL_LAN)
            }
        }
        sessionCoordinator.joinRoom(roomCode, transportKind = TransportChannelKind.LOCAL_LAN, asSpectator = asSpectator)
        _uiState.update { cur ->
            val nextScreen = if (activeTable != null) {
                activeTable.copy(isNetworked = true)
            } else if (preset != null) {
                AppScreen.Lobby(preset = preset, ruleset = ruleset ?: preset.defaultRuleset, initialPlayMode = PlayMode.LAN_TCP_P2P)
            } else cur.screen
            cur.copy(
                screen = nextScreen,
                activeSyncMode = if (activeTable != null) PlayMode.LAN_TCP_P2P else cur.activeSyncMode,
                roomState = sessionCoordinator.roomState.value
            )
        }
    }

    // --- Local Wi-Fi Browser Host ---

    fun startLocalWebHost(context: Context? = null, preferredPort: Int = 8088, indexHtmlBytes: ByteArray? = null) {
        if (localWebHostServer?.isRunning == true) return
        val htmlProvider: () -> ByteArray = {
            indexHtmlBytes ?: runCatching {
                context?.assets?.open("web/index.html")?.use { it.readBytes() }
            }.getOrNull() ?: "<html><body><h2>Multiplayer Card Games Web Host</h2></body></html>".toByteArray(Charsets.UTF_8)
        }
        val pin = "%04d".format(java.security.SecureRandom().nextInt(10_000))
        val server = LocalWebHostServer(
            indexHtmlProvider = htmlProvider,
            bridge = createWebHostBridge(),
            joinPin = pin
        )
        localWebHostServer = server
        LocalWebHostService.onStopRequested = { stopLocalWebHost(context) }
        server.start(
            preferredPort = preferredPort,
            onStarted = { _, urls ->
                val primary = urls.firstOrNull().orEmpty()
                val qrUrl = if (primary.isNotBlank()) "$primary/?pin=$pin" else ""
                if (context != null && primary.isNotBlank()) {
                    // Keep the lock-screen notification URL free of the table PIN
                    LocalWebHostService.start(context, primary)
                }
                _uiState.update {
                    it.copy(
                        webHostRunning = true,
                        webHostUrl = qrUrl,
                        webHostUrls = urls,
                        webHostPin = pin
                    )
                }
                notifyWebStateChanged()
            },
            onError = { err ->
                _uiState.update {
                    it.copy(
                        webHostRunning = false,
                        webHostPin = "",
                        pendingInviteNotice = "Web Host error: $err"
                    )
                }
            }
        )
    }

    fun stopLocalWebHost(context: Context? = null) {
        localWebHostServer?.stop()
        localWebHostServer = null
        browserTokenToSeat.clear()
        if (context != null) {
            LocalWebHostService.stop(context)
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
    }

    private fun notifyWebStateChanged() {
        webStateVersion.incrementAndGet()
        localWebHostServer?.notifyStateChanged()
    }

    private fun createWebHostBridge(): CardWebHostBridge = object : CardWebHostBridge {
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
                gameTitle = st.customGameNames[preset.id] ?: preset.displayName,
                presetId = preset.id,
                fairPlayLabel = preset.fairPlayForSeatCount(seats.size).shortBadge,
                seats = seats,
                hostLanguageCode = st.effectiveLocale.code
            )
        }

        override fun currentTableSnapshotForSeat(seatIndex: Int): TableUiSnapshot? {
            val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return null
            return active.controller.snapshot(defaultViewerSeat = seatIndex, localeTag = _uiState.value.effectiveLocale.code)
        }

        override fun joinBrowserPlayer(displayName: String, existingToken: String?): CardWebJoinResult =
            synchronized(browserTokenToSeat) {
                if (!existingToken.isNullOrBlank()) {
                    browserTokenToSeat[existingToken]?.let { (seatIdx, savedName) ->
                        return CardWebJoinResult(ok = true, token = existingToken, seatIndex = seatIdx, displayName = savedName)
                    }
                }
                val cleanName = BotIdentityCatalog.sanitizeHumanName(displayName, fallback = "Browser Guest")
                val active = _uiState.value.screen as? AppScreen.ActiveTable
                val maxSeats = active?.controller?.seats?.size ?: activeLobbySeatCount.coerceAtLeast(2)
                val takenSeats = browserTokenToSeat.values.map { it.first }.toSet()
                val candidateSeat = (1 until maxSeats).firstOrNull { idx ->
                    if (idx in takenSeats) return@firstOrNull false
                    if (active != null) {
                        val s = active.controller.seats.getOrNull(idx) ?: return@firstOrNull false
                        s.peerId != _uiState.value.profile.publicKeyHex &&
                            (s.isAi || s.peerId.isBlank() || s.peerId.startsWith("open-") ||
                                s.peerId.startsWith("web-seat-") || s.peerId.startsWith("local-"))
                    } else true
                } ?: return CardWebJoinResult(ok = false, error = "All seats are currently taken")

                val token = "web-${PeerChannelCrypto.randomNonceHex(16)}"
                browserTokenToSeat[token] = candidateSeat to cleanName
                _uiState.update { st ->
                    st.copy(webHostPlayers = st.webHostPlayers + (candidateSeat to cleanName))
                }
                notifyWebStateChanged()
                CardWebJoinResult(ok = true, token = token, seatIndex = candidateSeat, displayName = cleanName)
            }

        override fun resolveSeatForToken(token: String): Pair<Int, String>? = browserTokenToSeat[token]

        override fun submitBrowserPlayCards(token: String, cardIds: List<Int>): CardWebActionResult {
            val (seatIdx, _) = browserTokenToSeat[token]
                ?: return CardWebActionResult(false, "Please join a seat first")
            if (cardIds.isEmpty() || cardIds.size > 64) {
                return CardWebActionResult(false, "Select between 1 and 64 cards")
            }
            val active = _uiState.value.screen as? AppScreen.ActiveTable
                ?: return CardWebActionResult(false, "Match has not started yet")
            val controller = active.controller
            val snap = controller.snapshot(defaultViewerSeat = seatIdx, localeTag = _uiState.value.effectiveLocale.code)
            val chosen = snap.handCards.filter { it.id in cardIds }
            if (chosen.isEmpty()) return CardWebActionResult(false, "Select at least one card")
            val res = controller.playSelectedCardsWithResult(seatIdx, chosen)
            if (!res.accepted) return CardWebActionResult(false, res.reason ?: "Illegal play")
            if (active.isNetworked) {
                sessionCoordinator.broadcastMove(controller.matchId, seatIdx, "PLAY:$seatIdx:${chosen.joinToString(",") { it.id.toString() }}")
            }
            recordDealReplayIfComplete(controller)
            _uiState.update { it.copy(tableTick = it.tableTick + 1) }
            notifyWebStateChanged()
            return CardWebActionResult(true)
        }

        override fun submitBrowserAction(token: String, actionId: String): CardWebActionResult {
            val (seatIdx, _) = browserTokenToSeat[token]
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
                sessionCoordinator.broadcastMove(controller.matchId, seatIdx, "ACT:$seatIdx:$effectiveAction")
            }
            recordDealReplayIfComplete(controller)
            _uiState.update { it.copy(tableTick = it.tableTick + 1) }
            notifyWebStateChanged()
            return CardWebActionResult(true)
        }
    }

    // --- Asynchronous Turn-by-Turn Sync (SMS / MMS / RCS / QR / NFC / UHF Audio) ---

    fun exportCurrentTurnPacket(lastActionSummary: String = ""): MessageTurnCodec.TurnPacket? {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return null
        val controller = active.controller
        val resync = controller.exportResyncState(spectators = sessionCoordinator.roomState.value.spectators)
        return MessageTurnCodec.createSignedPacket(
            resyncState = resync,
            profile = _uiState.value.profile,
            turnSequence = controller.dealNumber * 1000 + controller.currentActionHistory().size,
            lastActionSummary = lastActionSummary
        )
    }

    fun exportCurrentTurnCode(lastActionSummary: String = ""): String? =
        exportCurrentTurnPacket(lastActionSummary)?.let { MessageTurnCodec.encode(it) }

    fun exportCurrentTurnCompressedBytes(lastActionSummary: String = ""): ByteArray? =
        exportCurrentTurnPacket(lastActionSummary)?.let { MessageTurnCodec.encodeCompressedBytes(it) }

    fun exportCurrentTurnShareMessage(lastActionSummary: String = ""): String? {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return null
        val packet = exportCurrentTurnPacket(lastActionSummary) ?: return null
        val loc = _uiState.value.effectiveLocale.code
        val gameName = CatalogLocalizationRegistry.resolvePreset(active.controller.preset.id, loc)?.displayName
            ?: active.controller.preset.displayName
        val nextSeatIdx = active.controller.snapshot(localeTag = loc).activeSeatIndex
        val nextName = active.controller.seats.firstOrNull { it.seatIndex == nextSeatIdx }?.displayName
        return MessageTurnCodec.formatShareMessage(gameName = gameName, packet = packet, nextPlayerName = nextName)
    }

    private fun refreshTurnSyncPacket(
        controller: TableMatchController,
        lastActionSummary: String,
        triggerPrompt: Boolean = false
    ) {
        val resync = controller.exportResyncState(spectators = sessionCoordinator.roomState.value.spectators)
        val packet = MessageTurnCodec.createSignedPacket(
            resyncState = resync,
            profile = _uiState.value.profile,
            turnSequence = controller.dealNumber * 1000 + controller.currentActionHistory().size,
            lastActionSummary = lastActionSummary
        )
        val code = MessageTurnCodec.encode(packet)
        val loc = _uiState.value.effectiveLocale.code
        val gameName = CatalogLocalizationRegistry.resolvePreset(controller.preset.id, loc)?.displayName
            ?: controller.preset.displayName
        val nextSeatIdx = controller.snapshot(localeTag = loc).activeSeatIndex
        val nextName = controller.seats.firstOrNull { it.seatIndex == nextSeatIdx }?.displayName
        val shareText = MessageTurnCodec.formatShareMessage(gameName = gameName, packet = packet, nextPlayerName = nextName)
        _uiState.update {
            it.copy(
                lastTurnMessageCode = code,
                lastTurnShareText = shareText,
                pendingTurnSyncPrompt = triggerPrompt
            )
        }
    }

    fun importTurnCode(rawCodeOrLink: String, targetMode: PlayMode? = null): String? {
        val packet = runCatching { MessageTurnCodec.decode(rawCodeOrLink) }.getOrNull() ?: return null
        return applyDecodedTurnPacket(packet, targetMode ?: PlayMode.SMS_MMS_RCS)
    }

    fun importTurnCompressedBytes(bytes: ByteArray, targetMode: PlayMode = PlayMode.UHF_RADIO): String? {
        val packet = runCatching { MessageTurnCodec.decodeCompressedBytes(bytes) }.getOrNull() ?: return null
        return applyDecodedTurnPacket(packet, targetMode)
    }

    private fun applyDecodedTurnPacket(packet: MessageTurnCodec.TurnPacket, targetMode: PlayMode): String? {
        val verified = packet.verifySignature()
        val requiresSignature = packet.signatureHex.isNotBlank() ||
            PeerChannelCrypto.isValidEd25519Hex(packet.senderPeerId)
        if (requiresSignature && !verified) {
            _uiState.update {
                it.copy(pendingInviteNotice = "Rejected tampered turn packet (invalid Ed25519 signature)")
            }
            return null
        }
        val resync = packet.resyncState
        val preset = registry.getPreset(resync.presetId) ?: registry.allPresets().first()
        val controller = TableMatchController.fromResyncState(resync, preset, targetMode)
            .also { it.localeTag = _uiState.value.effectiveLocale.code }
        val badge = if (verified) "✓" else "(unsigned)"
        val notice = "Imported Deal #${resync.dealNumber} from ${packet.senderName.ifBlank { "opponent" }} $badge".trim()
        _uiState.update {
            it.copy(
                screen = AppScreen.ActiveTable(controller = controller, isNetworked = targetMode.isLiveNetworked),
                activeSyncMode = targetMode,
                tableTick = it.tableTick + 1,
                selectedCardIds = emptySet(),
                soloCoachHint = null,
                pendingTurnSyncPrompt = false,
                pendingInviteNotice = notice
            )
        }
        notifyWebStateChanged()
        return notice
    }

    // --- Mid-Match Live Sync Method Switching ---

    fun switchActiveMatchSyncMode(targetMode: PlayMode, context: Context? = null) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val controller = active.controller
        sessionCoordinator.updateActiveMatchContext(controller.matchId, controller.seats)

        when (targetMode) {
            PlayMode.LOCAL_WEB_HOST -> {
                startLocalWebHost(context)
            }
            PlayMode.SMS_MMS_RCS, PlayMode.UHF_RADIO -> {
                refreshTurnSyncPacket(controller, lastActionSummary = "Switched to ${targetMode.name}", triggerPrompt = false)
            }
            PlayMode.WEBRTC_P2P, PlayMode.LAN_TCP_P2P, PlayMode.NEARBY_P2P, PlayMode.USB_DIRECT_P2P -> {
                // Keep active table alive while updating transport kind
            }
            else -> Unit
        }
        _uiState.update {
            it.copy(
                screen = active.copy(isNetworked = targetMode.isLiveNetworked),
                activeSyncMode = targetMode,
                tableTick = it.tableTick + 1
            )
        }
        notifyWebStateChanged()
    }

    fun clearInviteNotice() {
        _uiState.update { it.copy(pendingInviteNotice = null) }
    }

    private fun joinRoomByPayload(
        payload: InviteLinkPayload,
        transportKind: TransportChannelKind,
        asSpectator: Boolean = false
    ) {
        val state = _uiState.value
        val preset = payload.presetId?.let { registry.getPreset(it) }
            ?: registry.getPreset("spades")
            ?: registry.allPresets().first()
        val ruleset = payload.rulesetCode?.let { code ->
            runCatching { RulesetCodec.fromShareCode(code) }.getOrNull()
        } ?: preset.defaultRuleset

        val liveTransport = transportFactory?.joinTransport(
            kind = transportKind,
            roomCode = payload.roomCode,
            profile = state.profile,
            settings = state.networkSettings,
            onJoined = { hostPeerId ->
                sessionCoordinator.joinRoom(
                    payload.roomCode,
                    hostPeerId = hostPeerId,
                    transportKind = transportKind,
                    asSpectator = asSpectator
                )
                syncRoomState()
            },
            onError = { err ->
                sessionCoordinator.reportError("Room ${payload.roomCode}: $err")
                syncRoomState()
            }
        )
        if (liveTransport != null) {
            sessionCoordinator.attachTransport(liveTransport, transportKind)
        }
        sessionCoordinator.joinRoom(payload.roomCode, transportKind = transportKind, asSpectator = asSpectator)
        val playMode = playModeFor(transportKind)
        val loc = state.effectiveLocale.code
        val localizedPresetName = CatalogLocalizationRegistry.resolvePreset(preset.id, loc)?.displayName ?: preset.displayName
        _uiState.update {
            it.copy(
                screen = AppScreen.Lobby(preset = preset, ruleset = ruleset, initialPlayMode = playMode),
                roomState = sessionCoordinator.roomState.value,
                pendingInviteNotice = GameplayLocalization.ui("joinedRoomNoticeFormat", loc, payload.roomCode, localizedPresetName)
            )
        }
    }

    private fun handleIncomingLobbySync(sync: TableMessage.LobbySync) {
        val ruleset = runCatching { RulesetCodec.fromShareCode(sync.rulesetCode) }.getOrNull() ?: return
        val boundedSeats = sync.seats.take(32)
        if (boundedSeats.size < 2) return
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
        _uiState.update {
            it.copy(
                screen = AppScreen.ActiveTable(controller = controller, isNetworked = true),
                activeSyncMode = playMode,
                roomState = sessionCoordinator.roomState.value,
                tableTick = it.tableTick + 1,
                selectedCardIds = emptySet(),
                soloCoachHint = null
            )
        }
        notifyWebStateChanged()
    }

    private fun handleIncomingRulesPreview(preview: TableMessage.LobbyRulesPreview) {
        val preset = registry.getPreset(preview.presetId) ?: return
        val ruleset = runCatching { RulesetCodec.fromShareCode(preview.rulesetCode) }.getOrDefault(preset.defaultRuleset)
        val playMode = playModeFor(sessionCoordinator.roomState.value.transportKind)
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
                soloCoachHint = null
            )
        }
    }

    private fun handleIncomingResyncRequest(fromPeerId: String, req: TableMessage.ResyncRequest) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val controller = active.controller
        if (!sessionCoordinator.roomState.value.isHost) return
        if (req.matchId.isBlank() || controller.matchId != req.matchId) return
        if (fromPeerId.isBlank() || fromPeerId != req.peerId) return
        // Only seated human players may receive ResyncState (which carries dealSeed); never spectators or outsiders!
        val seat = controller.seats.firstOrNull { !it.isAi && it.peerId == fromPeerId } ?: return
        controller.setSeatBotTakeover(seat.seatIndex, holding = false)
        sessionCoordinator.broadcastBotTakeover(controller.matchId, seat.seatIndex, botHolding = false)
        val state = controller.exportResyncState(spectators = sessionCoordinator.roomState.value.spectators)
        sessionCoordinator.sendResyncState(fromPeerId, state)
        _uiState.update { it.copy(roomState = sessionCoordinator.roomState.value, tableTick = it.tableTick + 1) }
    }

    private fun handleIncomingResyncState(resync: TableMessage.ResyncState) {
        val preset = registry.getPreset(resync.presetId) ?: registry.allPresets().first()
        val playMode = playModeFor(sessionCoordinator.roomState.value.transportKind)
        val controller = TableMatchController.fromResyncState(resync, preset, playMode)
            .also { it.localeTag = _uiState.value.effectiveLocale.code }
        sessionCoordinator.updateActiveMatchContext(resync.matchId, resync.seats)
        _uiState.update {
            it.copy(
                screen = AppScreen.ActiveTable(controller = controller, isNetworked = true),
                activeSyncMode = playMode,
                roomState = sessionCoordinator.roomState.value,
                tableTick = it.tableTick + 1,
                selectedCardIds = emptySet(),
                soloCoachHint = null
            )
        }
        notifyWebStateChanged()
    }

    private fun handleIncomingBotTakeover(takeover: TableMessage.SeatBotTakeover) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        if (active.controller.matchId != takeover.matchId) return
        active.controller.setSeatBotTakeover(takeover.seatIndex, takeover.botHolding)
        _uiState.update { it.copy(roomState = sessionCoordinator.roomState.value, tableTick = it.tableTick + 1) }
        notifyWebStateChanged()
    }

    private fun handleApprovedHouseRuleProposal(key: String, value: String) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        val updated = active.controller.ruleset.withHouseRule(key, value)
        active.controller.applyUpdatedRulesetForNextDeal(updated)
        _uiState.update { it.copy(roomState = sessionCoordinator.roomState.value, tableTick = it.tableTick + 1) }
        notifyWebStateChanged()
    }

    private fun handleRemoteSeatMove(matchId: String, encodedAction: String) {
        val active = _uiState.value.screen as? AppScreen.ActiveTable ?: return
        if (active.controller.matchId != matchId) return
        if (active.controller.applySerializedAction(encodedAction)) {
            recordDealReplayIfComplete(active.controller)
            _uiState.update { it.copy(tableTick = it.tableTick + 1) }
            notifyWebStateChanged()
        }
    }

    private fun recordDealReplayIfComplete(controller: TableMatchController) {
        if (controller.isDealComplete()) {
            repository.appendDealReplay(controller.exportReplayRecord())
            _uiState.update { it.copy(dealHistory = repository.loadDealHistory()) }
        }
    }

    private fun syncRoomState() {
        _uiState.update { it.copy(roomState = sessionCoordinator.roomState.value) }
    }

    fun playModeFor(kind: TransportChannelKind): PlayMode = when (kind) {
        TransportChannelKind.INTERNET_WEBRTC -> PlayMode.WEBRTC_P2P
        TransportChannelKind.LOCAL_LAN -> PlayMode.LAN_TCP_P2P
        TransportChannelKind.OFFLINE_NEARBY -> PlayMode.NEARBY_P2P
        TransportChannelKind.USB_DIRECT -> PlayMode.USB_DIRECT_P2P
        TransportChannelKind.LOCAL_WEB_HOST -> PlayMode.LOCAL_WEB_HOST
        TransportChannelKind.SMS_MMS_RCS -> PlayMode.SMS_MMS_RCS
        TransportChannelKind.UHF_RADIO -> PlayMode.UHF_RADIO
    }

    private fun transportKindFor(playMode: PlayMode): TransportChannelKind = when (playMode) {
        PlayMode.LAN_TCP_P2P -> TransportChannelKind.LOCAL_LAN
        PlayMode.NEARBY_P2P -> TransportChannelKind.OFFLINE_NEARBY
        PlayMode.USB_DIRECT_P2P -> TransportChannelKind.USB_DIRECT
        PlayMode.LOCAL_WEB_HOST -> TransportChannelKind.LOCAL_WEB_HOST
        PlayMode.SMS_MMS_RCS -> TransportChannelKind.SMS_MMS_RCS
        PlayMode.UHF_RADIO -> TransportChannelKind.UHF_RADIO
        else -> TransportChannelKind.INTERNET_WEBRTC
    }

    private fun mergeConnectedPeersIntoSeats(
        seats: List<Seat>,
        connectedPeers: Map<String, String>,
        startingChips: Long
    ): List<Seat> {
        val claimed = sessionCoordinator.roomState.value.claimedSeats
        val assignedPeerIds = mutableSetOf<String>()
        val result = seats.toMutableList()

        // First assign any explicitly claimed seats (#60)
        for ((seatIdx, peerId) in claimed) {
            val name = connectedPeers[peerId] ?: continue
            if (seatIdx in result.indices && assignedPeerIds.add(peerId)) {
                result[seatIdx] = Seat(
                    seatIndex = seatIdx,
                    peerId = peerId,
                    displayName = name,
                    isAi = false,
                    playChips = startingChips
                )
            }
        }
        // Then fill remaining seats in order with unclaimed connected peers
        val remainingPeers = connectedPeers.entries.filter { it.key !in assignedPeerIds }
        var pIdx = 0
        for (idx in result.indices) {
            if (pIdx >= remainingPeers.size) break
            if (idx !in claimed || claimed[idx] !in connectedPeers) {
                val peer = remainingPeers[pIdx++]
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
        stopLocalWebHost()
        NfcHcePayloadStore.clear()
        discoveryCoordinator?.stopDiscovery()
        transportFactory?.stopActiveTransport()
        sessionCoordinator.leaveRoom()
    }
}

class AppViewModelFactory(private val context: Context) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val appCtx = context.applicationContext
        val permissionChecker = AndroidPermissionChecker(appCtx)
        return AppViewModel(
            repository = LocalPersistenceRepository(appCtx),
            registry = DefaultFamilyRegistry.create(),
            transportFactory = AndroidLiveTransportFactory(appCtx, permissionChecker),
            discoveryCoordinator = AndroidLobbyDiscoveryCoordinator(appCtx, permissionChecker),
            permissionChecker = permissionChecker
        ) as T
    }
}
