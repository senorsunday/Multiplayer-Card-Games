package com.cardgames.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.model.InviteLinkCodec
import com.cardgames.core.model.LearnerOverlayConfig
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.multiplayer.TvParty

// TV party mode's TV side, shared by the browser and Android TV builds (:web compiles this file).

/** Everything the TV shows, read from [TvParty] on each change so Compose sees a new value. */
data class TvScreenState(
    val partyCode: String?,
    val players: List<TvParty.Player>,
    val tableCode: String?,
    val presetId: String,
    val table: com.cardgames.core.engine.TableUiSnapshot?,
    val tableConnected: Boolean,
    val roomProblem: String?,
    val tableProblem: String?
) {
    companion object {
        fun of(party: TvParty) = TvScreenState(
            partyCode = party.partyCode,
            players = party.players,
            tableCode = party.tableCode,
            presetId = party.presetId,
            table = party.table?.snapshot(),
            tableConnected = party.tableConnected,
            roomProblem = party.roomProblem,
            tableProblem = party.tableProblem
        )
    }
}

/**
 * The whole TV: the party lobby between games, the table during one. It lays itself out as if the
 * screen were about 600dp high, whatever its resolution, so it reads the same from across a room on a
 * TV, a projector or a laptop plugged into one.
 *
 * @param joinUrl what the QR code opens on a phone, given the party code
 * @param siteLabel the address to type instead of scanning
 */
@Composable
fun TvScreen(
    state: TvScreenState,
    joinUrl: (String) -> String,
    siteLabel: String,
    skin: RegionalSuitSkin,
    onShowTable: (String) -> Unit,
    onFullScreen: (() -> Unit)?,
    onExit: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val outer = LocalDensity.current
        val scale = minOf(maxHeight / TV_HEIGHT, maxWidth / TV_MIN_WIDTH).coerceAtLeast(0.4f)
        // Text size settings are for a screen at arm's length; here the scale already does that job.
        CompositionLocalProvider(LocalDensity provides Density(outer.density * scale, 1f)) {
            ProvideWindowLayout {
                if (state.tableCode == null) {
                    TvLobby(state, joinUrl, siteLabel, onShowTable, onFullScreen, onExit)
                } else {
                    TvTable(state, skin, onExit)
                }
            }
        }
    }
}

private val TV_HEIGHT = 600.dp
private val TV_MIN_WIDTH = 860.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvLobby(
    state: TvScreenState,
    joinUrl: (String) -> String,
    siteLabel: String,
    onShowTable: (String) -> Unit,
    onFullScreen: (() -> Unit)?,
    onExit: () -> Unit
) {
    val loc = LocalAppLocale.current.code
    fun t(key: String, vararg args: Any?) = GameplayLocalization.party(key, loc, *args)
    var askCode by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
        Text(
            t("title"),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(40.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                Modifier.widthIn(max = 340.dp).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
            ) {
                val code = state.partyCode
                if (code == null || state.roomProblem != null) {
                    CircularProgressIndicator()
                    Text(t("openingRoom"), style = MaterialTheme.typography.titleMedium)
                    state.roomProblem?.let {
                        SelectableText {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                } else {
                    QrCodeView(payload = joinUrl(code), caption = t("scanToJoin"), sizeDp = 220.dp)
                    SelectableText {
                        Text(t("orOpen", ltr(siteLabel)), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    }
                    Text(t("enterCode"), style = MaterialTheme.typography.bodyMedium)
                    TvCode(code)
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
                Text(t("playersHere"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (state.players.isEmpty()) {
                    Text(t("nobodyYet"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        state.players.forEachIndexed { i, p -> PartyPlayerChip(p.name, isHost = i == 0, isAway = p.isAway) }
                    }
                }
                Text(
                    state.players.firstOrNull()?.let { t("choosingFormat", it.name) } ?: t("firstIsHost"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
                Text(t("tvPrivacy"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { askCode = true }) { Text(t("showTable")) }
            if (onFullScreen != null) TextButton(onClick = onFullScreen) { Text(t("fullScreen")) }
            TextButton(onClick = onExit) { Text(t("exit")) }
        }
    }

    if (askCode) {
        var typed by remember { mutableStateOf("") }
        val field = remember { FocusRequester() }
        val submit = {
            if (typed.length >= 4) {
                askCode = false
                onShowTable(typed)
            }
        }
        AlertDialog(
            onDismissRequest = { askCode = false },
            title = { Text(t("showTable")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(t("showTableHelp"))
                    // Ready to type: with a TV remote, getting to the field takes several presses.
                    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { raw -> typed = InviteLinkCodec.roomCodeFromInput(raw) },
                        label = { Text(t("tableCode")) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submit() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(field)
                    )
                }
            },
            confirmButton = { Button(onClick = submit, enabled = typed.length >= 4) { Text(t("show")) } },
            dismissButton = { TextButton(onClick = { askCode = false }) { Text(t("cancel")) } }
        )
    }
}

@Composable
private fun TvTable(state: TvScreenState, skin: RegionalSuitSkin, onExit: () -> Unit) {
    val loc = LocalAppLocale.current.code
    fun t(key: String, vararg args: Any?) = GameplayLocalization.party(key, loc, *args)
    val table = state.table
    Column(Modifier.fillMaxSize()) {
        if (table == null) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
            ) {
                CatalogLocalizationRegistry.resolvePreset(state.presetId, loc)?.displayName?.let {
                    Text(it, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                }
                CircularProgressIndicator()
                Text(t("openingTable"), style = MaterialTheme.typography.titleMedium)
                state.tableProblem?.let { SelectableText { Text(it, color = MaterialTheme.colorScheme.error) } }
                // Without a party there is no host to bring the TV back here, so offer the way out.
                if (state.players.isEmpty()) TextButton(onClick = onExit) { Text(t("cancel")) }
            }
        } else {
            if (!state.tableConnected) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        t("hostReconnecting"),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }
            Box(Modifier.weight(1f)) {
                AdaptiveTableScreen(
                    snapshot = table,
                    selectedCardIds = emptySet(),
                    skin = skin,
                    learnerOverlay = LearnerOverlayConfig(),
                    hapticsEnabled = false,
                    soundEnabled = false,
                    lastCalloutBanner = null,
                    onToggleCardSelection = {},
                    onPlaySelected = {},
                    onTriggerAction = {},
                    onConfirmPrivacyHandoff = {},
                    onCycleSkin = {},
                    onEmitCallout = {},
                    onPauseAndExit = {},
                    isNetworked = true,
                    tableOnly = true
                )
                // Latecomers can still join the party, and play from the next game.
                state.partyCode?.let { code ->
                    Text(
                        t("joinBadgeFormat", ltr(code)),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = 24.dp, vertical = 20.dp)
                    )
                }
            }
        }
    }
}

/** Isolates a code or address, so right-to-left sentences don't reorder it. */
private fun ltr(text: String) = "\u2066$text\u2069"

@Composable
private fun TvCode(code: String) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        SelectableText {
            Text(
                code,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 44.sp,
                letterSpacing = 6.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/** One player in the party, on the TV and on the phones. */
@Composable
fun PartyPlayerChip(name: String, isHost: Boolean, isAway: Boolean = false) {
    val loc = LocalAppLocale.current.code
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isHost) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.semantics(mergeDescendants = true) {}
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isHost) Icon(AppIcons.EmojiEvents, contentDescription = null, modifier = Modifier.size(20.dp))
            SelectableText {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
            }
            val note = when {
                isAway -> GameplayLocalization.party("away", loc)
                isHost -> GameplayLocalization.party("host", loc)
                else -> null
            }
            if (note != null) Text(note, style = MaterialTheme.typography.labelMedium)
        }
    }
}
