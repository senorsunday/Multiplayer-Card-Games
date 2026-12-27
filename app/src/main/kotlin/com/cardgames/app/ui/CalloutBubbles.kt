package com.cardgames.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.cardgames.core.model.Seat
import com.cardgames.core.table.ShownCallout
import kotlinx.coroutines.delay

/**
 * What Players have just called out. It lies over the table, because a row that comes and goes would move
 * a button from under someone's finger, and it lets taps through to what is beneath.
 */
@Composable
internal fun CalloutBubbles(callouts: List<ShownCallout>, seats: List<Seat>, style: TextStyle, modifier: Modifier = Modifier) {
    // Kept when the screen turns, so that old callouts don't come back.
    var goneUpTo by rememberSaveable { mutableStateOf(0L) }
    Column(modifier, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        for (said in callouts) {
            val name = seats.firstOrNull { it.seatIndex == said.seatIndex }?.displayName ?: continue
            if (said.id <= goneUpTo) continue
            key(said.id) {
                LaunchedEffect(Unit) {
                    delay(CALLOUT_SHOWN_MS)
                    goneUpTo = maxOf(goneUpTo, said.id)
                }
                Text(
                    text = said.callout.saidBy(name),
                    style = style,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .background(MaterialTheme.colorScheme.inverseSurface, MaterialTheme.shapes.large)
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}

private const val CALLOUT_SHOWN_MS = 5_000L
