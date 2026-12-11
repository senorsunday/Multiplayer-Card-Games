package com.cardgames.app.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.cardgames.app.network.AppPermissions

/**
 * Reusable Compose helper that requests missing Android runtime permissions on demand
 * and resumes the caller's action immediately once the user responds.
 */
class RuntimePermissionGate internal constructor(
    private val context: Context,
    private val launchRequest: (Array<String>, (Map<String, Boolean>) -> Unit) -> Unit
) {
    fun runWithPermissions(
        permissions: List<String>,
        allowProceedOnDenial: Boolean = false,
        onDenied: (List<String>) -> Unit = {},
        onGranted: () -> Unit
    ) {
        val missing = AppPermissions.missingPermissions(context, permissions)
        if (missing.isEmpty()) {
            onGranted()
            return
        }
        launchRequest(AppPermissions.runtimeRequestFor(missing)) { results ->
            val stillMissing = missing.filter { perm ->
                results[perm] != true && !AppPermissions.hasPermission(context, perm)
            }
            if (stillMissing.isEmpty()) {
                onGranted()
            } else {
                onDenied(stillMissing)
                if (allowProceedOnDenial) {
                    onGranted()
                }
            }
        }
    }

    /**
     * Requests Wi-Fi & Bluetooth lobby-scanning permissions and reports which local channels
     * are now permitted (handling partial grants cleanly on Android 12).
     */
    fun requestLobbyScanPermissions(
        onComplete: (wifiGranted: Boolean, nearbyGranted: Boolean, missing: List<String>) -> Unit
    ) {
        val required = AppPermissions.lobbyScanPermissionsForSdk()
        val missing = AppPermissions.missingPermissions(context, required)
        if (missing.isEmpty()) {
            onComplete(true, true, emptyList())
            return
        }
        launchRequest(AppPermissions.runtimeRequestFor(missing)) { results ->
            fun isGranted(perm: String): Boolean =
                results[perm] == true || AppPermissions.hasPermission(context, perm)

            val wifiGranted = AppPermissions.wifiDiscoveryPermissionsForSdk().all(::isGranted)
            val nearbyGranted = AppPermissions.nearbyPermissionsForSdk().all(::isGranted)
            val stillMissing = required.filterNot(::isGranted)
            onComplete(wifiGranted, nearbyGranted, stillMissing)
        }
    }
}

private class PendingPermissionCallbackHolder {
    var callback: ((Map<String, Boolean>) -> Unit)? = null
}

@Composable
fun rememberRuntimePermissionGate(): RuntimePermissionGate {
    val context = LocalContext.current
    val callbackHolder = remember { PendingPermissionCallbackHolder() }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val pending = callbackHolder.callback
        callbackHolder.callback = null
        pending?.invoke(result)
    }
    return remember(context, launcher) {
        RuntimePermissionGate(context = context) { perms, onResult ->
            callbackHolder.callback = onResult
            launcher.launch(perms)
        }
    }
}
