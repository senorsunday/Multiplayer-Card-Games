package com.cardgames.app.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.cardgames.app.network.AppPermissions
import com.cardgames.app.network.LocalRadios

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
        radios: LocalRadios,
        onComplete: (wifiGranted: Boolean, bluetoothGranted: Boolean, missing: List<String>) -> Unit
    ) {
        val required = AppPermissions.lobbyScanPermissionsForSdk(radios = radios)
        val missing = AppPermissions.missingPermissions(context, required)
        if (missing.isEmpty()) {
            onComplete(true, radios.any, emptyList())
            return
        }
        launchRequest(AppPermissions.runtimeRequestFor(missing)) { results ->
            fun isGranted(perm: String): Boolean =
                results[perm] == true || AppPermissions.hasPermission(context, perm)

            val wifiGranted = AppPermissions.wifiDiscoveryPermissionsForSdk().all(::isGranted)
            val bluetoothGranted = (radios.nearby && AppPermissions.nearbyPermissionsForSdk().all(::isGranted)) ||
                (radios.bluetooth && AppPermissions.bluetoothPermissionsForSdk().all(::isGranted))
            val stillMissing = required.filterNot(::isGranted)
            onComplete(wifiGranted, bluetoothGranted, stillMissing)
        }
    }
}

/**
 * One system permission request runs at a time. A request that starts while another is pending is queued
 * and launched after the pending result arrives, so every request's result reaches its own continuation.
 */
private class PendingPermissionCallbackHolder {
    var callback: ((Map<String, Boolean>) -> Unit)? = null
    var launch: ((Array<String>) -> Unit)? = null
    private val queued = ArrayDeque<Pair<Array<String>, (Map<String, Boolean>) -> Unit>>()

    fun request(perms: Array<String>, continuation: (Map<String, Boolean>) -> Unit) {
        if (callback != null) {
            queued.addLast(perms to continuation)
            return
        }
        start(perms, continuation)
    }

    fun onResult(result: Map<String, Boolean>) {
        val pending = callback
        callback = null
        pending?.invoke(result)
        if (callback == null) {
            val next = queued.removeFirstOrNull() ?: return
            start(next.first, next.second)
        }
    }

    private fun start(perms: Array<String>, continuation: (Map<String, Boolean>) -> Unit) {
        callback = continuation
        val launched = runCatching { launch?.invoke(perms) ?: error("Permission launcher unavailable") }.isSuccess
        if (!launched) {
            // Could not show the system dialog: report the request as not granted and move on to the next.
            onResult(emptyMap())
        }
    }
}

@Composable
fun rememberRuntimePermissionGate(): RuntimePermissionGate {
    val context = LocalContext.current
    val callbackHolder = remember { PendingPermissionCallbackHolder() }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        callbackHolder.onResult(result)
    }
    return remember(context, launcher) {
        callbackHolder.launch = { perms -> launcher.launch(perms) }
        RuntimePermissionGate(context = context) { perms, onResult ->
            callbackHolder.request(perms, onResult)
        }
    }
}
