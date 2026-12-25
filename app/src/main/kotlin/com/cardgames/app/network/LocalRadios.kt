package com.cardgames.app.network

/** Which same-room radio connections this device can use at all, whatever the permissions. */
data class LocalRadios(
    /** Google Nearby Connections, which needs Google Play services. */
    val nearby: Boolean = true,
    /** Android's own Bluetooth LE channels, which need Android 10. */
    val bluetooth: Boolean = true
) {
    val any: Boolean get() = nearby || bluetooth

    fun supports(channel: TransportChannelKind): Boolean = when (channel) {
        TransportChannelKind.OFFLINE_NEARBY -> nearby
        TransportChannelKind.BLUETOOTH -> bluetooth
        else -> true
    }
}
