package com.cardgames.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cardgames.app.LeavePrompt
import com.cardgames.app.LeavingMeans
import com.cardgames.app.ui.theme.keyboardFocusRing
import com.cardgames.core.catalog.GameplayLocalization

/** Asks before leaving a table that other people are at, saying what leaving does to it. */
@Composable
internal fun LeaveTableDialog(
    prompt: LeavePrompt,
    localeTag: String,
    /** Players the Host can hand the table to instead of closing it, as peer ID to name. */
    hostTransferTargets: Map<String, String>,
    onTransferHost: (String) -> Unit,
    onLeave: () -> Unit,
    onStay: () -> Unit
) {
    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onStay,
        title = { Text(GameplayLocalization.ui("leaveTableTitle", localeTag)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    when (prompt.means) {
                        LeavingMeans.OTHERS_PLAY_ON -> GameplayLocalization.ui("leaveTableGuest", localeTag)
                        LeavingMeans.WAIT_FOR_TURN_CODE -> GameplayLocalization.ui("leaveTableTurnGuest", localeTag)
                        LeavingMeans.CLOSES_AND_SAVES ->
                            GameplayLocalization.ui("leaveTableHostFormat", localeTag, prompt.otherPlayers)
                        LeavingMeans.CLOSES_FINISHED ->
                            GameplayLocalization.ui("leaveTableHostOverFormat", localeTag, prompt.otherPlayers)
                        LeavingMeans.CLOSES_UNSAVED -> GameplayLocalization.ui("leaveTableUnsaved", localeTag)
                    }
                )
                HostTransferMenu(hostTransferTargets, localeTag, sendsTable = true, onTransferHost = onTransferHost)
            }
        },
        confirmButton = {
            Button(onClick = onLeave, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(GameplayLocalization.ui("leaveTable", localeTag))
            }
        },
        dismissButton = {
            TextButton(onClick = onStay, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(GameplayLocalization.ui("stayAtTable", localeTag))
            }
        }
    )
}
