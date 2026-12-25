package com.cardgames.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.core.model.PlayMode

/** False on devices without Google Play services, where every Nearby option is hidden. */
val LocalNearbyAvailable = staticCompositionLocalOf { true }

/** Channels a room code can be joined over, in the order the join forms list them. */
internal fun joinableChannels(nearbyAvailable: Boolean): List<TransportChannelKind> = listOfNotNull(
    TransportChannelKind.INTERNET_WEBRTC,
    TransportChannelKind.LOCAL_LAN,
    TransportChannelKind.OFFLINE_NEARBY.takeIf { nearbyAvailable },
    TransportChannelKind.USB_DIRECT
)

/** Channels the Lobbies tab lists tables from, in display order. */
internal fun discoveryChannels(nearbyAvailable: Boolean): List<TransportChannelKind> = listOfNotNull(
    TransportChannelKind.LOCAL_LAN,
    TransportChannelKind.OFFLINE_NEARBY.takeIf { nearbyAvailable },
    TransportChannelKind.INTERNET_WEBRTC
)

/** These play modes without Nearby when the device can't use it. */
internal fun List<PlayMode>.offeredOnThisDevice(nearbyAvailable: Boolean): List<PlayMode> =
    if (nearbyAvailable) this else filter { it != PlayMode.NEARBY_P2P }

/** What a scan for local tables searches: Bluetooth is only used by Nearby. */
internal fun scannedRadios(nearbyAvailable: Boolean): String = if (nearbyAvailable) "Wi-Fi & Bluetooth" else "Wi-Fi"
