package com.cardgames.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.cardgames.app.network.LocalRadios
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.model.PlayMode

/** Which same-room radios this device can use; options for the others are hidden. */
val LocalRadiosAvailable = staticCompositionLocalOf { LocalRadios() }

/** Channels a room code can be joined over, in the order the join forms list them. */
internal fun joinableChannels(radios: LocalRadios): List<TransportChannelKind> = listOf(
    TransportChannelKind.INTERNET_WEBRTC,
    TransportChannelKind.LOCAL_LAN,
    TransportChannelKind.OFFLINE_NEARBY,
    TransportChannelKind.BLUETOOTH,
    TransportChannelKind.USB_DIRECT
).filter(radios::supports)

/** Channels the Lobbies tab lists tables from, in display order. */
internal fun discoveryChannels(radios: LocalRadios): List<TransportChannelKind> = listOf(
    TransportChannelKind.LOCAL_LAN,
    TransportChannelKind.OFFLINE_NEARBY,
    TransportChannelKind.BLUETOOTH,
    TransportChannelKind.INTERNET_WEBRTC
).filter(radios::supports)

/** These play modes without the ones this device can't use. */
internal fun List<PlayMode>.offeredOnThisDevice(radios: LocalRadios): List<PlayMode> = filter {
    when (it) {
        PlayMode.NEARBY_P2P -> radios.nearby
        PlayMode.BLUETOOTH_P2P -> radios.bluetooth
        else -> true
    }
}

/** What a scan for local tables searches. */
internal fun scannedRadios(radios: LocalRadios, localeTag: String): String =
    GameplayLocalization.app(if (radios.any) "wifiAndBluetooth" else "wifi", localeTag)
