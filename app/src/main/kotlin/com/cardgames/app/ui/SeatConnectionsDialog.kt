@file:OptIn(ExperimentalLayoutApi::class)

package com.cardgames.app.ui

import com.cardgames.app.ui.theme.keyboardFocusRing
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cardgames.app.SeatConnectionsView
import com.cardgames.app.network.SafetyCodeToCompare
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.ConnectionKind

/**
 * The Hub's list of who plays over what at a mixed table. Each Player's connection can change
 * mid-match; the switch waits for a Safe Point (not their turn, or between Deals) so nobody gains
 * a look at cards or an extra move.
 */
@Composable
fun SeatConnectionsDialog(
    view: SeatConnectionsView,
    seats: List<Seat>,
    /** The safety code for each connected device, by peer ID. */
    safetyCodes: Map<String, String> = emptyMap(),
    isHub: Boolean,
    onRequestSwitch: (seatIndex: Int, to: ConnectionKind) -> String?,
    botHeldSeats: Set<Int> = emptySet(),
    onLetAiHold: (seatIndex: Int, holding: Boolean) -> Unit = { _, _ -> },
    onOpenSendTurn: () -> Unit,
    onOpenImportTurn: () -> Unit,
    onDismiss: () -> Unit,
    onRetryFailed: () -> Unit = {},
    onReleaseSeat: (seatIndex: Int) -> Unit = {}
) {
    val uiLoc = LocalAppLocale.current.code
    var lastResult by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text(GameplayLocalization.app("playerConnections", uiLoc)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    GameplayLocalization.app("aChangeWaitsUntilIts", uiLoc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                for ((seatIdx, kind) in view.connections.entries.sortedBy { it.key }) {
                    val seat = seats.firstOrNull { it.seatIndex == seatIdx }
                    val name = seat?.displayName ?: GameplayLocalization.app("seatFormat", uiLoc, seatIdx + 1)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("S${seatIdx + 1} · $name", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = GameplayLocalization.status(view.statuses[seatIdx].orEmpty(), uiLoc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        view.joinInfo[seatIdx]?.let { info ->
                            Text(GameplayLocalization.app("joinFormat", uiLoc, GameplayLocalization.status(info, uiLoc)), style = MaterialTheme.typography.bodySmall)
                        }
                        seat?.let { safetyCodes[it.peerId] }?.let { SafetyCodeLine(SafetyCodeToCompare(name, it)) }
                        if (isHub && seatIdx in view.failedSeats) {
                            TextButton(onClick = onRetryFailed) { Text(GameplayLocalization.app("tryThisConnectionAgain", uiLoc)) }
                        }
                        if (isHub && seatIdx in view.waitingSeats) {
                            val held = seatIdx in botHeldSeats
                            TextButton(onClick = { onLetAiHold(seatIdx, !held) }) {
                                Text(if (held) GameplayLocalization.app("waitForThemInstead", uiLoc) else GameplayLocalization.app("letAnAiHoldThe", uiLoc))
                            }
                        }
                        if (isHub && seatIdx in view.ownedWaitingSeats) {
                            TextButton(onClick = { onReleaseSeat(seatIdx) }) { Text(GameplayLocalization.app("letSomeoneElseTakeThis", uiLoc)) }
                        }
                        view.pending[seatIdx]?.let { next ->
                            Text(
                                GameplayLocalization.app("switchingToAtTheNextFormat", uiLoc, connectionLabel(next, uiLoc)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (seatIdx == 0 || !isHub) {
                            Text("${connectionBucketLabel(kind.bucket, uiLoc)} · ${connectionLabel(kind, uiLoc)}", style = MaterialTheme.typography.bodyMedium)
                        } else {
                            SeatConnectionPicker(
                                seatLabel = "S${seatIdx + 1}",
                                selected = view.pending[seatIdx] ?: kind,
                                choices = view.choices,
                                onSelect = { next ->
                                    if (next != kind || view.pending[seatIdx] != null) {
                                        lastResult = onRequestSwitch(seatIdx, next)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                if (view.turnCodeSeats.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onOpenSendTurn) { Text(GameplayLocalization.app("sendTurn", uiLoc)) }
                        OutlinedButton(onClick = onOpenImportTurn) { Text(GameplayLocalization.app("importReply", uiLoc)) }
                    }
                }
                lastResult?.let {
                    Text(
                        GameplayLocalization.status(it, uiLoc),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(GameplayLocalization.app("done", uiLoc)) } }
    )
}
