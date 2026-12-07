package com.cardgames.app.network

import android.content.Context
import com.cardgames.core.model.PlayerProfile

/**
 * Unified representation of an open multiplayer table discovered across any supported transport:
 * Same Wi-Fi (LAN mDNS), Offline Proximity (Nearby Bluetooth/Wi-Fi Direct), or Internet Public Rooms.
 */
data class DiscoveredLobby(
    val id: String,
    val channel: TransportChannelKind,
    val hostName: String,
    val presetId: String? = null,
    val roomCode: String? = null,
    val lanHost: String? = null,
    val lanPort: Int? = null,
    val nearbyEndpointId: String? = null,
    val currentPlayers: Int = 1,
    val maxPlayers: Int? = null,
    val topology: String? = null,
    val discoveredAtMs: Long = System.currentTimeMillis()
)

data class ParsedBeacon(
    val hostName: String,
    val presetId: String? = null,
    val maxPlayers: Int? = null
)

/**
 * Encodes and parses compact table metadata inside LAN mDNS service names and Nearby endpoint names
 * (<= 60 chars for DNS-SD compatibility) while remaining backwards-compatible with legacy "MCG-<host>" names.
 */
object LobbyBeaconCodec {
    private const val PREFIX = "MCG|"

    fun encode(hostName: String, presetId: String?, maxPlayers: Int?): String {
        val cleanHost = hostName.replace("|", " ").trim().ifBlank { "Host" }.take(20)
        val cleanPreset = presetId?.replace("|", "")?.trim()?.take(24).orEmpty()
        val seats = maxPlayers?.takeIf { it in 2..32 }?.toString().orEmpty()
        return "$PREFIX$cleanHost|$cleanPreset|$seats".take(60)
    }

    fun parse(rawLabel: String): ParsedBeacon {
        val trimmed = rawLabel.filter { !it.isISOControl() }.trim()
        if (trimmed.startsWith(PREFIX)) {
            val parts = trimmed.removePrefix(PREFIX).split("|")
            val host = parts.getOrNull(0)?.trim()?.take(32)?.ifBlank { "Host" } ?: "Host"
            val preset = parts.getOrNull(1)?.trim()?.take(48)?.ifBlank { null }
            val seats = parts.getOrNull(2)?.trim()?.toIntOrNull()?.takeIf { it in 2..32 }
            return ParsedBeacon(hostName = host, presetId = preset, maxPlayers = seats)
        }
        val legacyHost = trimmed.removePrefix("MCG-").trim().take(32).ifBlank { "Local Host" }
        return ParsedBeacon(hostName = legacyHost)
    }
}

interface LobbyDiscoveryListener {
    fun onLobbyDiscovered(lobby: DiscoveredLobby)
    fun onLobbyLost(lobbyId: String)
    fun onInternetRoomsReplaced(rooms: List<DiscoveredLobby>)
    fun onChannelStatus(channel: TransportChannelKind, status: String)
}

/**
 * Multi-transport discovery abstraction so [com.cardgames.app.AppViewModel] can scan
 * Same Wi-Fi (LAN), Offline Proximity (Nearby), and Internet Open Rooms identically on Android and in JVM tests.
 */
interface LobbyDiscoveryCoordinator {
    fun startDiscovery(
        profile: PlayerProfile,
        settings: NetworkSettings,
        listener: LobbyDiscoveryListener
    )

    fun refreshInternetRooms(
        settings: NetworkSettings,
        listener: LobbyDiscoveryListener
    )

    fun stopDiscovery()
}

/**
 * Android multi-channel lobby scanner uniting [LanSocketTransport] (mDNS/NSD),
 * [NearbyConnectionsTransport] (Bluetooth/Wi-Fi Direct), and [RemoteRelayTransport] (`/rooms`).
 */
class AndroidLobbyDiscoveryCoordinator(
    private val appContext: Context,
    private val permissionChecker: LocalDiscoveryPermissionChecker = AndroidPermissionChecker(appContext)
) : LobbyDiscoveryCoordinator {

    private var lanScanner: LanSocketTransport? = null
    private var nearbyScanner: NearbyConnectionsTransport? = null

    override fun startDiscovery(
        profile: PlayerProfile,
        settings: NetworkSettings,
        listener: LobbyDiscoveryListener
    ) {
        stopDiscovery()

        // 1. Same Wi-Fi (LAN mDNS / NSD) — strictly gated by runtime permission
        if (!permissionChecker.hasWifiDiscoveryPermission()) {
            listener.onChannelStatus(TransportChannelKind.LOCAL_LAN, "Permission required")
        } else {
            runCatching {
                val lan = LanSocketTransport(appContext, profile.publicKeyHex, profile.displayName, profile.privateKeyHex)
                lanScanner = lan
                listener.onChannelStatus(TransportChannelKind.LOCAL_LAN, "Scanning Wi-Fi...")
                lan.startDiscovery(
                    onLobbyFound = { found ->
                        val parsed = LobbyBeaconCodec.parse(found.serviceName)
                        val hostAddr = found.host.hostAddress ?: return@startDiscovery
                        if (found.port !in 1..65535 || !LocalWebHostServer.isStrictLocalIpOrLoopback(hostAddr)) {
                            return@startDiscovery
                        }
                        listener.onLobbyDiscovered(
                            DiscoveredLobby(
                                id = "lan:${found.serviceName}",
                                channel = TransportChannelKind.LOCAL_LAN,
                                hostName = parsed.hostName,
                                presetId = parsed.presetId,
                                lanHost = hostAddr,
                                lanPort = found.port,
                                maxPlayers = parsed.maxPlayers
                            )
                        )
                    },
                    onLobbyLost = { serviceName ->
                        listener.onLobbyLost("lan:$serviceName")
                    },
                    onError = { err ->
                        listener.onChannelStatus(TransportChannelKind.LOCAL_LAN, err)
                    }
                )
            }.onFailure { err ->
                listener.onChannelStatus(
                    TransportChannelKind.LOCAL_LAN,
                    err.message ?: "Wi-Fi discovery unavailable"
                )
            }
        }

        // 2. Offline Proximity (Google Nearby Connections: Bluetooth + Wi-Fi Direct) — strictly gated by runtime permission
        if (!permissionChecker.hasNearbyPermission()) {
            listener.onChannelStatus(TransportChannelKind.OFFLINE_NEARBY, "Permission required")
        } else {
            runCatching {
                val nearby = NearbyConnectionsTransport(appContext, profile.publicKeyHex, profile.displayName)
                nearbyScanner = nearby
                listener.onChannelStatus(TransportChannelKind.OFFLINE_NEARBY, "Scanning Nearby...")
                nearby.startDiscovery(
                    onEndpointFound = { endpointId, endpointName ->
                        val parsed = LobbyBeaconCodec.parse(endpointName)
                        listener.onLobbyDiscovered(
                            DiscoveredLobby(
                                id = "nearby:$endpointId",
                                channel = TransportChannelKind.OFFLINE_NEARBY,
                                hostName = parsed.hostName,
                                presetId = parsed.presetId,
                                nearbyEndpointId = endpointId,
                                maxPlayers = parsed.maxPlayers
                            )
                        )
                    },
                    onEndpointLost = { endpointId ->
                        listener.onLobbyLost("nearby:$endpointId")
                    },
                    onError = { err ->
                        listener.onChannelStatus(TransportChannelKind.OFFLINE_NEARBY, err)
                    }
                )
            }.onFailure { err ->
                listener.onChannelStatus(
                    TransportChannelKind.OFFLINE_NEARBY,
                    err.message ?: "Nearby discovery unavailable"
                )
            }
        }

        // 3. Internet Open Rooms Directory — only query automatically when user opted in
        if (settings.autoRefreshOnlineRooms) {
            refreshInternetRooms(settings, listener)
        } else {
            listener.onChannelStatus(TransportChannelKind.INTERNET_WEBRTC, "Auto-refresh off • Tap Refresh")
        }
    }

    override fun refreshInternetRooms(
        settings: NetworkSettings,
        listener: LobbyDiscoveryListener
    ) {
        listener.onChannelStatus(TransportChannelKind.INTERNET_WEBRTC, "Checking online rooms...")
        RemoteRelayTransport.fetchPublicRooms(
            settings = settings,
            onResult = { rooms ->
                listener.onInternetRoomsReplaced(rooms)
                listener.onChannelStatus(
                    TransportChannelKind.INTERNET_WEBRTC,
                    if (rooms.isEmpty()) "Connected • No public rooms" else "${rooms.size} open"
                )
            },
            onError = { err ->
                listener.onChannelStatus(TransportChannelKind.INTERNET_WEBRTC, err)
            }
        )
    }

    override fun stopDiscovery() {
        runCatching { lanScanner?.stopAll() }
        runCatching { nearbyScanner?.stopAll() }
        lanScanner = null
        nearbyScanner = null
    }
}
