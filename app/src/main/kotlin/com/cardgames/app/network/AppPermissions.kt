package com.cardgames.app.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.model.JoinInviteCodec
import com.cardgames.core.model.PlayMode

/**
 * Pure abstraction for checking whether local wireless discovery permissions are granted.
 * Enables deterministic JVM unit testing without an Android [Context].
 */
interface LocalDiscoveryPermissionChecker {
    fun hasWifiDiscoveryPermission(): Boolean
    fun hasNearbyPermission(): Boolean

    /** Permissions for [BluetoothTransport]. */
    fun hasBluetoothPermission(): Boolean = hasNearbyPermission()

    /** Which of these connections can work on this device at all, whatever the permissions. */
    fun availableRadios(): LocalRadios = LocalRadios()

    /** Whether a scan would find anything over [channel]: this device supports it and it is permitted. */
    fun canScanOver(channel: TransportChannelKind): Boolean = availableRadios().supports(channel) && when (channel) {
        TransportChannelKind.OFFLINE_NEARBY -> hasNearbyPermission()
        TransportChannelKind.BLUETOOTH -> hasBluetoothPermission()
        else -> hasWifiDiscoveryPermission()
    }
}

/** Always-granted checker for pure-JVM unit tests. */
object AllowAllPermissionChecker : LocalDiscoveryPermissionChecker {
    override fun hasWifiDiscoveryPermission(): Boolean = true
    override fun hasNearbyPermission(): Boolean = true
}

/** Android-backed [LocalDiscoveryPermissionChecker] delegating to [AppPermissions]. */
class AndroidPermissionChecker(private val appContext: Context) : LocalDiscoveryPermissionChecker {
    override fun hasWifiDiscoveryPermission(): Boolean = AppPermissions.hasWifiDiscoveryPermissions(appContext)
    override fun hasNearbyPermission(): Boolean = AppPermissions.hasNearbyPermissions(appContext)
    override fun hasBluetoothPermission(): Boolean =
        AppPermissions.hasAllPermissions(appContext, AppPermissions.bluetoothPermissionsForSdk())
    override fun availableRadios(): LocalRadios = LocalRadios(
        nearby = GooglePlayServices.isPresent(appContext),
        bluetooth = BluetoothTransport.isSupported(appContext)
    )
}

/**
 * Single source of truth for Android runtime permissions required by multiplayer transports,
 * local Wi-Fi / Bluetooth discovery, camera QR scanning, audio modem listening, and foreground
 * Web Host notifications across Android API levels.
 */
object AppPermissions {

    /**
     * Runtime permissions required for Google Nearby Connections (Bluetooth + Wi-Fi Direct)
     * advertising, discovery, and peer connections on [sdkInt].
     */
    fun nearbyPermissionsForSdk(sdkInt: Int = Build.VERSION.SDK_INT): List<String> = when {
        sdkInt >= Build.VERSION_CODES.TIRAMISU -> listOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.NEARBY_WIFI_DEVICES
        )
        sdkInt >= Build.VERSION_CODES.S -> listOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        else -> listOf(
            Manifest.permission.ACCESS_FINE_LOCATION
        )
    }

    /** Runtime permissions to host, scan and connect with [BluetoothTransport] on [sdkInt]. */
    fun bluetoothPermissionsForSdk(sdkInt: Int = Build.VERSION.SDK_INT): List<String> =
        if (sdkInt >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            // Before Android 12, only a Bluetooth scan needs a runtime permission, and it is location.
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    /**
     * Runtime permissions required before scanning or advertising on local Wi-Fi (NSD / mDNS)
     * so the app never scans local Wi-Fi without explicit user permission.
     */
    fun wifiDiscoveryPermissionsForSdk(sdkInt: Int = Build.VERSION.SDK_INT): List<String> = when {
        sdkInt >= Build.VERSION_CODES.TIRAMISU -> listOf(
            Manifest.permission.NEARBY_WIFI_DEVICES
        )
        sdkInt >= Build.VERSION_CODES.S -> listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        else -> listOf(
            Manifest.permission.ACCESS_FINE_LOCATION
        )
    }

    /**
     * Combined runtime permissions required for full local lobby scanning (Wi-Fi, Nearby and Bluetooth),
     * leaving out those only needed by [radios] this device doesn't have.
     */
    fun lobbyScanPermissionsForSdk(
        sdkInt: Int = Build.VERSION.SDK_INT,
        radios: LocalRadios = LocalRadios()
    ): List<String> = buildList {
        addAll(wifiDiscoveryPermissionsForSdk(sdkInt))
        if (radios.nearby) addAll(nearbyPermissionsForSdk(sdkInt))
        if (radios.bluetooth) addAll(bluetoothPermissionsForSdk(sdkInt))
    }.distinct()

    /**
     * Runtime permissions for posting the Local Wi-Fi Browser Host foreground service notification
     * on Android 13+ (API 33+).
     */
    fun notificationPermissionsForSdk(sdkInt: Int = Build.VERSION.SDK_INT): List<String> =
        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            emptyList()
        }

    /** Runtime permissions required for a [TransportChannelKind]. */
    fun requiredPermissionsForChannel(
        channel: TransportChannelKind,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): List<String> = when (channel) {
        TransportChannelKind.OFFLINE_NEARBY -> nearbyPermissionsForSdk(sdkInt)
        TransportChannelKind.BLUETOOTH -> bluetoothPermissionsForSdk(sdkInt)
        TransportChannelKind.LOCAL_LAN -> wifiDiscoveryPermissionsForSdk(sdkInt)
        TransportChannelKind.LOCAL_WEB_HOST -> notificationPermissionsForSdk(sdkInt)
        TransportChannelKind.INTERNET_WEBRTC,
        TransportChannelKind.USB_DIRECT,
        TransportChannelKind.SMS_MMS_RCS,
        TransportChannelKind.ULTRASONIC_AUDIO -> emptyList()
    }

    /** Runtime permissions required when hosting or switching to a [PlayMode]. */
    fun requiredPermissionsForPlayMode(
        playMode: PlayMode,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): List<String> = when (playMode) {
        PlayMode.NEARBY_P2P -> nearbyPermissionsForSdk(sdkInt)
        PlayMode.BLUETOOTH_P2P -> bluetoothPermissionsForSdk(sdkInt)
        PlayMode.LAN_TCP_P2P -> wifiDiscoveryPermissionsForSdk(sdkInt)
        PlayMode.LOCAL_WEB_HOST -> notificationPermissionsForSdk(sdkInt)
        PlayMode.SOLO_AI,
        PlayMode.PASS_AND_PLAY,
        PlayMode.SPLIT_TABLE,
        PlayMode.WEBRTC_P2P,
        PlayMode.USB_DIRECT_P2P,
        PlayMode.SMS_MMS_RCS,
        PlayMode.ULTRASONIC_AUDIO -> emptyList()
    }

    /**
     * Runtime permissions needed before applying a decoded [JoinInviteCodec.JoinInvite].
     * Direct LAN IP:port connects over TCP without Wi-Fi scanning, while keyless LAN discovery
     * and Nearby Offline require local discovery permissions.
     */
    fun requiredPermissionsForJoinInvite(
        invite: JoinInviteCodec.JoinInvite,
        sdkInt: Int = Build.VERSION.SDK_INT,
        radios: LocalRadios = LocalRadios()
    ): List<String> = when {
        // An invite carrying a turn imports that turn without connecting, so it needs no radio.
        invite.turnCode.isNotBlank() -> emptyList()
        // Refused with an explanation, so there is nothing to ask permission for.
        invite.channel == JoinInviteCodec.JoinChannel.OFFLINE_NEARBY && !radios.nearby -> emptyList()
        invite.channel == JoinInviteCodec.JoinChannel.BLUETOOTH && !radios.bluetooth -> emptyList()
        else -> requiredPermissionsForInviteChannel(invite, sdkInt)
    }

    private fun requiredPermissionsForInviteChannel(invite: JoinInviteCodec.JoinInvite, sdkInt: Int): List<String> = when (invite.channel) {
        JoinInviteCodec.JoinChannel.OFFLINE_NEARBY -> nearbyPermissionsForSdk(sdkInt)
        JoinInviteCodec.JoinChannel.BLUETOOTH -> bluetoothPermissionsForSdk(sdkInt)
        JoinInviteCodec.JoinChannel.LOCAL_LAN -> {
            if (invite.lanHost.isNotBlank() && invite.lanPort in 1..65535) emptyList()
            else wifiDiscoveryPermissionsForSdk(sdkInt)
        }
        else -> emptyList()
    }

    fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun hasAllPermissions(context: Context, permissions: Collection<String>): Boolean =
        permissions.all { hasPermission(context, it) }

    fun missingPermissions(context: Context, permissions: Collection<String>): List<String> =
        permissions.distinct().filterNot { hasPermission(context, it) }

    /**
     * The permission array to hand to the runtime request for [missing]. Some Android 12 / 12L
     * releases ignore a request for ACCESS_FINE_LOCATION alone, so an approximate-only user could
     * never upgrade to precise location: whenever fine location is requested, coarse is included
     * in the same request even if it is already granted.
     */
    fun runtimeRequestFor(missing: List<String>): Array<String> {
        val fine = Manifest.permission.ACCESS_FINE_LOCATION
        val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
        return if (fine in missing && coarse !in missing) (missing + coarse).toTypedArray() else missing.toTypedArray()
    }

    fun hasNearbyPermissions(context: Context): Boolean =
        hasAllPermissions(context, nearbyPermissionsForSdk())

    fun hasWifiDiscoveryPermissions(context: Context): Boolean =
        hasAllPermissions(context, wifiDiscoveryPermissionsForSdk())

    fun hasNotificationPermission(context: Context): Boolean =
        hasAllPermissions(context, notificationPermissionsForSdk())

    fun describeMissingPermissions(missing: Collection<String>, localeTag: String = "en"): String {
        val labels = linkedSetOf<String>()
        for (perm in missing) {
            when (perm) {
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT -> labels += GameplayLocalization.app("permissionBluetooth", localeTag)
                Manifest.permission.NEARBY_WIFI_DEVICES -> labels += GameplayLocalization.app("permissionNearbyWifi", localeTag)
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION -> labels += GameplayLocalization.app("permissionLocation", localeTag)
                Manifest.permission.POST_NOTIFICATIONS -> labels += GameplayLocalization.app("permissionNotifications", localeTag)
                Manifest.permission.CAMERA -> labels += GameplayLocalization.app("permissionCamera", localeTag)
                Manifest.permission.RECORD_AUDIO -> labels += GameplayLocalization.app("permissionMicrophone", localeTag)
            }
        }
        return if (labels.isEmpty()) GameplayLocalization.app("permissionUnnamed", localeTag) else labels.joinToString(" & ")
    }
}
