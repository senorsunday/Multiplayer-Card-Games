package com.cardgames.app.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cardgames.app.network.AppPermissions
import com.cardgames.app.network.TurnNotifier
import com.cardgames.app.ui.theme.keyboardFocusRing
import com.cardgames.core.catalog.GameplayLocalization

/**
 * Asks once, at the first table with people on other devices, whether to alert the Player to their turn.
 * Android's own question comes only after a yes here.
 */
@Composable
internal fun TurnAlertOffer(onAnswer: (Boolean) -> Unit) {
    val loc = LocalAppLocale.current.code
    val permissions = rememberRuntimePermissionGate()
    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        // Closing it any other way counts as a no, so that it doesn't come back at every table.
        onDismissRequest = { onAnswer(false) },
        title = { Text(GameplayLocalization.settings("turnAlerts", loc)) },
        text = { Text(GameplayLocalization.ui("turnAlertOffer", loc)) },
        confirmButton = {
            Button(onClick = { permissions.askToNotify(onAnswer) }) { Text(GameplayLocalization.ui("turnOnAlerts", loc)) }
        },
        dismissButton = {
            TextButton(onClick = { onAnswer(false) }) { Text(GameplayLocalization.ui("noThanks", loc)) }
        }
    )
}

/** The switch in Settings, which also says when Android's own settings keep alerts from showing. */
@Composable
internal fun TurnAlertSwitch(isOn: Boolean, onChange: (Boolean) -> Unit) {
    val loc = LocalAppLocale.current.code
    val context = LocalContext.current
    val permissions = rememberRuntimePermissionGate()
    var canNotify by remember { mutableStateOf(TurnNotifier.canNotify(context)) }
    var wasRefused by remember { mutableStateOf(false) }
    // The Player may come back from Android's settings.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) canNotify = TurnNotifier.canNotify(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    AccessibleSwitchRow(
        title = GameplayLocalization.settings("turnAlerts", loc),
        subtitle = GameplayLocalization.settings("turnAlertsSub", loc),
        status = if (!canNotify && (isOn || wasRefused)) GameplayLocalization.app("notificationsAreOff", loc) else null,
        checked = isOn && canNotify,
        onCheckedChange = { wanted ->
            if (!wanted) {
                onChange(false)
            } else {
                permissions.askToNotify { granted ->
                    canNotify = granted && TurnNotifier.canNotify(context)
                    wasRefused = !canNotify
                    onChange(granted)
                }
            }
        }
    )
}

private fun RuntimePermissionGate.askToNotify(onAnswer: (Boolean) -> Unit) = runWithPermissions(
    permissions = AppPermissions.notificationPermissionsForSdk(),
    onDenied = { onAnswer(false) },
    onGranted = { onAnswer(true) }
)
