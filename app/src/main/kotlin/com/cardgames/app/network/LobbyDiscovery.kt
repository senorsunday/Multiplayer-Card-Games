package com.cardgames.app.network

import android.content.Context
import android.os.Build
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
    val maxPlayers: Int? = null,
    val roomCode: String? = null
)

/**
 * Encodes and parses compact table metadata inside LAN mDNS service names and Nearby endpoint names
 * (<= 63 UTF-8 bytes, the DNS-SD limit).
 */
object LobbyBeaconCodec {
    private const val PREFIX = "MCG|"
    const val MAX_DNS_SD_BYTES = 63
    private const val MAX_PRESET_ID_BYTES = 32
    /** Android adds " (2)" to a name that is taken on the Wi-Fi, such as by this host's own last announcement. */
    private val RENAMED = Regex("""\s\(\d+\)$""")

    /** Truncates [input] strictly on Unicode code-point boundaries so its UTF-8 encoding is <= [maxBytes]. */
    fun truncateUtf8Bytes(input: String, maxBytes: Int): String {
        if (maxBytes <= 0 || input.isEmpty()) return ""
        val sb = StringBuilder()
        var usedBytes = 0
        var i = 0
        while (i < input.length) {
            val cp = input.codePointAt(i)
            val charCount = Character.charCount(cp)
            val cpBytes = when {
                cp <= 0x7F -> 1
                cp <= 0x7FF -> 2
                cp <= 0xFFFF -> 3
                else -> 4
            }
            if (usedBytes + cpBytes > maxBytes) break
            sb.appendCodePoint(cp)
            usedBytes += cpBytes
            i += charCount
        }
        return sb.toString()
    }

    fun encode(
        hostName: String,
        presetId: String?,
        maxPlayers: Int?,
        roomCode: String? = null
    ): String {
        val cleanCode = roomCode?.trim()?.uppercase()?.filter { it in 'A'..'Z' || it in '0'..'9' }?.take(8).orEmpty()
        // Preset IDs must survive intact (the joiner resolves them by exact ID); the longest built-in
        // ID is 26 bytes. With an 8-char room code this still leaves >= 14 bytes for the host name.
        val cleanPreset = truncateUtf8Bytes(presetId?.replace("|", "")?.trim().orEmpty(), MAX_PRESET_ID_BYTES)
        val seats = maxPlayers?.takeIf { it in 2..32 }?.toString().orEmpty()
        val suffix = if (cleanCode.isNotEmpty()) "|$cleanPreset|$seats|$cleanCode" else "|$cleanPreset|$seats"
        // Room stays free for what Android may add to the name (see [RENAMED]), or the code would be cut off.
        val hostBudget = (MAX_DNS_SD_BYTES - 5 - PREFIX.toByteArray(Charsets.UTF_8).size - suffix.toByteArray(Charsets.UTF_8).size)
            .coerceAtLeast(4)
        val cleanHost = truncateUtf8Bytes(
            hostName.replace("|", " ").filter { !it.isISOControl() }.trim().ifBlank { "Host" },
            hostBudget
        ).ifBlank { "Host" }
        return truncateUtf8Bytes("$PREFIX$cleanHost$suffix", MAX_DNS_SD_BYTES)
    }

    /** The first [n] characters, never splitting an emoji or other surrogate pair. */
    private fun String.takeCodePoints(n: Int): String {
        if (codePointCount(0, length) <= n) return this
        return substring(0, offsetByCodePoints(0, n))
    }

    /** The table [rawLabel] advertises, or null when it isn't one of ours. */
    fun parse(rawLabel: String): ParsedBeacon? {
        val trimmed = rawLabel.filter { !it.isISOControl() }.trim().replace(RENAMED, "")
        if (!trimmed.startsWith(PREFIX)) return null
        val parts = trimmed.removePrefix(PREFIX).split("|")
        val host = parts.getOrNull(0)?.trim()?.takeCodePoints(32)?.ifBlank { "Host" } ?: "Host"
        val preset = parts.getOrNull(1)?.trim()?.take(48)?.ifBlank { null }
        val seats = parts.getOrNull(2)?.trim()?.toIntOrNull()?.takeIf { it in 2..32 }
        val code = parts.getOrNull(3)?.trim()?.uppercase()?.filter { it in 'A'..'Z' || it in '0'..'9' }?.take(16)?.ifBlank { null }
        return ParsedBeacon(hostName = host, presetId = preset, maxPlayers = seats, roomCode = code)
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
        listener: LobbyDiscoveryListener,
        forceRefreshOnlineRooms: Boolean = false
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
    private val permissionChecker: LocalDiscoveryPermissionChecker = AndroidPermissionChecker(appContext),
    /** Games a Bluetooth table can be running; its announcement only has room for a fingerprint. */
    private val presetIds: Collection<String> = emptyList()
) : LobbyDiscoveryCoordinator {

    private var lanScanner: LanSocketTransport? = null
    private var nearbyScanner: NearbyConnectionsTransport? = null
    private var bluetoothScanner: BluetoothTransport? = null
    /** Generation of the latest online-room refresh; older responses are ignored. */
    private val internetRefreshGeneration = java.util.concurrent.atomic.AtomicLong(0)
    /** Generation of the current LAN scan; callbacks from a stopped scan are ignored. */
    private val lanScanGeneration = java.util.concurrent.atomic.AtomicLong(0)

    override fun startDiscovery(
        profile: PlayerProfile,
        settings: NetworkSettings,
        listener: LobbyDiscoveryListener,
        forceRefreshOnlineRooms: Boolean
    ) {
        stopDiscovery()

        // 1. Same Wi-Fi (LAN mDNS / NSD) — strictly gated by runtime permission
        if (!permissionChecker.hasWifiDiscoveryPermission()) {
            listener.onChannelStatus(TransportChannelKind.LOCAL_LAN, "Permission required")
        } else {
            runCatching {
                val lan = LanSocketTransport(appContext, profile.publicKeyHex, profile.displayName, profile.privateKeyHex)
                lanScanner = lan
                val lanGeneration = lanScanGeneration.get()
                listener.onChannelStatus(TransportChannelKind.LOCAL_LAN, "Scanning Wi-Fi...")
                lan.startDiscovery(
                    onLobbyFound = { found ->
                        if (lanGeneration != lanScanGeneration.get()) return@startDiscovery
                        val parsed = LobbyBeaconCodec.parse(found.serviceName) ?: return@startDiscovery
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
                                roomCode = parsed.roomCode,
                                lanHost = hostAddr,
                                lanPort = found.port,
                                maxPlayers = parsed.maxPlayers
                            )
                        )
                    },
                    onLobbyLost = { serviceName ->
                        if (lanGeneration == lanScanGeneration.get()) listener.onLobbyLost("lan:$serviceName")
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

        // 2. Offline Proximity (Google Nearby Connections: Bluetooth + Wi-Fi Direct) — strictly gated by runtime permission,
        // and skipped on devices without Google Play services
        if (!permissionChecker.availableRadios().nearby) {
            listener.onChannelStatus(TransportChannelKind.OFFLINE_NEARBY, "Not available on this device")
        } else if (!permissionChecker.hasNearbyPermission()) {
            listener.onChannelStatus(TransportChannelKind.OFFLINE_NEARBY, "Permission required")
        } else {
            runCatching {
                val nearby = NearbyConnectionsTransport(
                    context = appContext,
                    localPeerId = profile.publicKeyHex,
                    displayName = profile.displayName,
                    localPrivateKeyHex = profile.privateKeyHex
                )
                nearbyScanner = nearby
                listener.onChannelStatus(TransportChannelKind.OFFLINE_NEARBY, "Scanning Nearby...")
                nearby.startDiscovery(
                    onEndpointFound = { endpointId, endpointName ->
                        val parsed = LobbyBeaconCodec.parse(endpointName) ?: return@startDiscovery
                        listener.onLobbyDiscovered(
                            DiscoveredLobby(
                                id = "nearby:$endpointId",
                                channel = TransportChannelKind.OFFLINE_NEARBY,
                                hostName = parsed.hostName,
                                presetId = parsed.presetId,
                                roomCode = parsed.roomCode,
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

        // 3. Bluetooth, for tables hosted without Google Play services
        scanBluetooth(profile, listener)

        // 4. Internet Open Rooms Directory — query automatically only when opted in, or once on manual Refresh
        if (settings.autoRefreshOnlineRooms || forceRefreshOnlineRooms) {
            refreshInternetRooms(settings, listener)
        } else {
            listener.onChannelStatus(TransportChannelKind.INTERNET_WEBRTC, "Auto-refresh off • Tap Refresh")
        }
    }

    private fun scanBluetooth(profile: PlayerProfile, listener: LobbyDiscoveryListener) {
        val channel = TransportChannelKind.BLUETOOTH
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !permissionChecker.availableRadios().bluetooth) {
            listener.onChannelStatus(channel, "Not available on this device")
            return
        }
        if (!permissionChecker.hasBluetoothPermission()) {
            listener.onChannelStatus(channel, "Permission required")
            return
        }
        val scanner = BluetoothTransport(appContext, profile.publicKeyHex, profile.displayName, profile.privateKeyHex)
        bluetoothScanner = scanner
        listener.onChannelStatus(channel, "Scanning Bluetooth...")
        scanner.startDiscovery(
            presetIds = presetIds,
            onFound = { table ->
                listener.onLobbyDiscovered(
                    DiscoveredLobby(
                        id = "bluetooth:${table.roomCode}",
                        channel = channel,
                        hostName = table.hostName,
                        presetId = table.presetId,
                        roomCode = table.roomCode
                    )
                )
            },
            onLost = { code -> listener.onLobbyLost("bluetooth:$code") },
            onError = { err -> listener.onChannelStatus(channel, err) }
        )
    }

    override fun refreshInternetRooms(
        settings: NetworkSettings,
        listener: LobbyDiscoveryListener
    ) {
        val generation = internetRefreshGeneration.incrementAndGet()
        listener.onChannelStatus(TransportChannelKind.INTERNET_WEBRTC, "Checking online rooms...")
        RemoteRelayTransport.fetchPublicRooms(
            settings = settings,
            onResult = { rooms ->
                if (generation != internetRefreshGeneration.get()) return@fetchPublicRooms
                listener.onInternetRoomsReplaced(rooms)
                listener.onChannelStatus(
                    TransportChannelKind.INTERNET_WEBRTC,
                    if (rooms.isEmpty()) "Connected • No public rooms" else "${rooms.size} open"
                )
            },
            onError = { err ->
                if (generation != internetRefreshGeneration.get()) return@fetchPublicRooms
                listener.onChannelStatus(TransportChannelKind.INTERNET_WEBRTC, err)
            }
        )
    }

    override fun stopDiscovery() {
        // Invalidate any in-flight online-room refresh so it cannot repopulate a stopped lobby list.
        internetRefreshGeneration.incrementAndGet()
        lanScanGeneration.incrementAndGet()
        runCatching { lanScanner?.stopAll() }
        // Discovery-only teardown: a full stopAll() would forget the endpoint a lobby join is about to request.
        runCatching { nearbyScanner?.stopScanning() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) bluetoothScanner?.stopAll()
        lanScanner = null
        nearbyScanner = null
        bluetoothScanner = null
    }
}
