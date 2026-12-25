package com.cardgames.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cardgames.app.LeftTable
import com.cardgames.app.network.MultiplayerRoomState
import com.cardgames.core.catalog.GameplayLocalization

/**
 * Shown on the home tabs while a room is still open behind them, so its lobby is one tap away, or
 * after leaving someone else's table, so a Player who left by mistake can go straight back.
 */
@Composable
internal fun RoomBar(
    roomState: MultiplayerRoomState,
    leftTable: LeftTable?,
    onReturnToRoom: () -> Unit,
    onRejoin: () -> Unit,
    onDismissLeftTable: () -> Unit,
    modifier: Modifier = Modifier
) {
    val loc = LocalAppLocale.current.code
    if (!roomState.isActive && leftTable == null) return
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = when {
                    roomState.isActive && roomState.isHost ->
                        GameplayLocalization.ui("hostingCodeFormat", loc, roomState.roomCode)
                    roomState.isActive -> GameplayLocalization.ui("inRoomCodeFormat", loc, roomState.roomCode)
                    else -> GameplayLocalization.ui("leftTableCodeFormat", loc, leftTable?.roomCode.orEmpty())
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f)
            )
            if (roomState.isActive) {
                Button(onClick = onReturnToRoom, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Text(GameplayLocalization.ui("returnToRoom", loc))
                }
            } else {
                Button(onClick = onRejoin, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Text(GameplayLocalization.ui("rejoinRoom", loc))
                }
                IconButton(onClick = onDismissLeftTable) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = LocalAppStrings.current.close,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}
