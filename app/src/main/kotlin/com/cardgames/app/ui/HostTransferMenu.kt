package com.cardgames.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cardgames.core.catalog.GameplayLocalization

/** The Host's lobby control for making another Player the Host. Shows nothing when nobody can take over. */
@Composable
fun HostTransferMenu(targets: Map<String, String>, localeTag: String, onTransferHost: (String) -> Unit) {
    if (targets.isEmpty()) return
    var open by remember { mutableStateOf(false) }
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
                        onTransferHost(peerId)
                    }
                )
            }
        }
    }
}
