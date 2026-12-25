package com.cardgames.app.network

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight

/**
 * Whether this device has Google Play services, which Nearby Connections runs on. Devices without it
 * (Fire tablets, recent Huawei phones, some custom ROMs) can install the app, but Nearby can't work there.
 */
object GooglePlayServices {
    fun isPresent(context: Context): Boolean = isPresent(
        runCatching { GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context) }
            .getOrDefault(ConnectionResult.SERVICE_MISSING)
    )

    /** An outdated or updating Google Play services still counts: the device has it and can fix it. */
    internal fun isPresent(connectionResult: Int): Boolean = when (connectionResult) {
        ConnectionResult.SERVICE_MISSING,
        ConnectionResult.SERVICE_DISABLED,
        ConnectionResult.SERVICE_INVALID -> false
        else -> true
    }
}
