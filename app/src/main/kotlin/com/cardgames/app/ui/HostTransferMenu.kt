package com.cardgames.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.theme.keyboardFocusRing
import com.cardgames.core.catalog.GameplayLocalization

/**
 * The Host's control for making another Player the Host. Shows nothing when nobody can take over. With
 * [sendsTable] (a Match is in progress) it first warns that the Player's device receives everyone's cards.
 */
@Composable
fun HostTransferMenu(targets: Map<String, String>, localeTag: String, sendsTable: Boolean = false, onTransferHost: (String) -> Unit) {
    if (targets.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<String?>(null) }
    asking?.let { peerId ->
        val name = targets[peerId] ?: return@let
        AlertDialog(
            modifier = Modifier.keyboardFocusRing(),
            onDismissRequest = { asking = null },
            title = { Text(GameplayLocalization.ui("makeHostFormat", localeTag, name)) },
            text = { Text(GameplayLocalization.ui("changeHostSendsCardsFormat", localeTag, name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        asking = null
                        onTransferHost(peerId)
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text(GameplayLocalization.ui("changeHost", localeTag)) }
            },
            dismissButton = {
                TextButton(onClick = { asking = null }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Text(GameplayLocalization.ui("cancel", localeTag))
                }
            }
        )
    }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
            Text(GameplayLocalization.ui("changeHost", localeTag))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            targets.forEach { (peerId, name) ->
                DropdownMenuItem(
                    text = { Text(GameplayLocalization.ui("makeHostFormat", localeTag, name)) },
                    onClick = {
                        open = false
                        if (sendsTable) asking = peerId else onTransferHost(peerId)
                    }
                )
            }
        }
    }
}
