package com.cardgames.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cardgames.app.ui.theme.keyboardFocusRing
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.ProjectLinks
import com.cardgames.core.model.InviteLinkCodec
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
    val callouts: List<com.cardgames.core.table.ShownCallout>,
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
            callouts = party.callouts,
            tableConnected = party.tableConnected,
            roomProblem = party.roomProblem,
            tableProblem = party.tableProblem
        )
    }
}

/**
 * The whole TV: the party lobby between games, the table during one. It lays itself out as if the
 * screen were about 400dp high, whatever its resolution, so everything on it is large enough to read
 * from across a room on a TV, a projector or a laptop plugged into one.
 *
 * @param joinUrl what the QR code opens on a phone, given the party code
 * @param siteLabel the address to type instead of scanning
 * @param askingToEnd shows the question whether to end the party for everyone who has joined it
 */
@Composable
fun TvScreen(
    state: TvScreenState,
    joinUrl: (String) -> String,
    siteLabel: String,
    skin: RegionalSuitSkin,
    onShowTable: (String) -> Unit,
    onFullScreen: (() -> Unit)?,
    onExit: () -> Unit,
    askingToEnd: Boolean = false,
    onEndParty: () -> Unit = {},
    onKeepParty: () -> Unit = {}
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val outer = LocalDensity.current
        val scale = minOf(maxHeight / TV_HEIGHT, maxWidth / TV_MIN_WIDTH).coerceAtLeast(0.4f)
        // Text size settings are for a screen at arm's length; here the scale already does that job.
        CompositionLocalProvider(LocalDensity provides Density(outer.density * scale, 1f)) {
            if (state.tableCode == null) {
                TvLobby(state, joinUrl, siteLabel, onShowTable, onFullScreen, onExit)
            } else {
                TvTable(state, skin, onExit)
            }
            if (askingToEnd) EndPartyDialog(onEndParty, onKeepParty)
        }
    }
}

private val TV_HEIGHT = 400.dp
private val TV_MIN_WIDTH = 640.dp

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
    val colors = MaterialTheme.colorScheme
    var askCode by remember { mutableStateOf(false) }
    var showSource by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            val code = state.partyCode
            val open = code != null && state.roomProblem == null
            Box(Modifier.width(260.dp), contentAlignment = Alignment.Center) {
                if (code != null && open) {
                    QrCodeView(payload = joinUrl(code), caption = t("scanToJoin"), sizeDp = 236.dp, captionStyle = TvText.large)
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        CircularProgressIndicator(Modifier.size(56.dp))
                        Text(t("openingRoom"), style = TvText.medium, textAlign = TextAlign.Center)
                        state.roomProblem?.let { SelectableText { Text(GameplayLocalization.status(it, loc), color = colors.error, style = TvText.small, textAlign = TextAlign.Center) } }
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                if (code != null && open) {
                    SelectableText {
                        Text(t("orOpen", ltr(siteLabel)) + " " + t("enterCode"), style = TvText.small, color = colors.onSurfaceVariant)
                    }
                    TvCode(code)
                } else {
                    Text(t("title"), style = TvText.huge, modifier = Modifier.semantics { heading() })
                }
                Text(
                    state.players.firstOrNull()?.let { t("choosingFormat", it.name) } ?: t("firstIsHost"),
                    style = TvText.large,
                    color = colors.primary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
                if (state.players.isEmpty()) {
                    Text(t("tvPrivacy"), style = TvText.small, color = colors.onSurfaceVariant)
                } else {
                    ShrinkToFit(Modifier.weight(1f, fill = false).fillMaxWidth(), Alignment.TopStart) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.players.forEachIndexed { i, p -> PartyPlayerChip(p.name, isHost = i == 0, isAway = p.isAway, onTv = true) }
                        }
                    }
                }
            }
        }
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TvButton(t("showTable")) { askCode = true }
            if (onFullScreen != null) TvButton(t("fullScreen"), onFullScreen)
            TvButton(t("sourceCode")) { showSource = true }
            TvButton(t("exit"), onExit)
        }
    }

    if (askCode) TvCodeDialog(onDismiss = { askCode = false }, onShowTable = { askCode = false; onShowTable(it) })
    if (showSource) SourceCodeDialog(onDismiss = { showSource = false })
}

@Composable
private fun TvButton(label: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.heightIn(min = 38.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
        Text(label, style = TvText.small, maxLines = 1)
    }
}

@Composable
private fun TvDialog(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    // A dialog is a window of its own, which goes back to the device's scale and needs its own focus ring.
    val tvDensity = LocalDensity.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalDensity provides tvDensity) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.keyboardFocusRing()) {
                Column(Modifier.width(460.dp).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            }
        }
    }
}

/** Asked before one press on the remote ends a party that phones have joined. Pressing OK again keeps it. */
@Composable
private fun EndPartyDialog(onEnd: () -> Unit, onKeep: () -> Unit) {
    val loc = LocalAppLocale.current.code
    fun t(key: String) = GameplayLocalization.party(key, loc)
    TvDialog(onDismiss = onKeep) {
        val keep = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { keep.requestFocus() } }
        Text(t("endPartyTitle"), style = TvText.large, modifier = Modifier.semantics { heading() })
        Text(t("endPartyText"), style = TvText.small)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            TextButton(onClick = onEnd) { Text(t("endParty"), style = TvText.medium) }
            Button(onClick = onKeep, modifier = Modifier.focusRequester(keep)) { Text(t("keepParty"), style = TvText.medium) }
        }
    }
}

/** Where the source code is. A TV may have no browser, so a phone opens the address. */
@Composable
private fun SourceCodeDialog(onDismiss: () -> Unit) {
    val loc = LocalAppLocale.current.code
    fun t(key: String) = GameplayLocalization.party(key, loc)
    TvDialog(onDismiss) {
        val close = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { close.requestFocus() } }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            QrCodeView(payload = ProjectLinks.REPOSITORY, caption = "GitHub", sizeDp = 160.dp, captionStyle = TvText.small)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(t("sourceCode"), style = TvText.large, modifier = Modifier.semantics { heading() })
                Text(t("sourceCodeHelp"), style = TvText.small)
                SelectableText {
                    Text(ltr(ProjectLinks.REPOSITORY.substringAfter("://")), style = TvText.small, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(onClick = onDismiss, modifier = Modifier.focusRequester(close)) { Text(GameplayLocalization.ui("close", loc), style = TvText.medium) }
        }
    }
}

@Composable
private fun TvCodeDialog(onDismiss: () -> Unit, onShowTable: (String) -> Unit) {
    val loc = LocalAppLocale.current.code
    fun t(key: String) = GameplayLocalization.party(key, loc)
    TvDialog(onDismiss) {
        var typed by remember { mutableStateOf("") }
        val field = remember { FocusRequester() }
        val submit = { if (typed.length >= 4) onShowTable(typed) }
        Text(t("showTable"), style = TvText.large, modifier = Modifier.semantics { heading() })
        Text(t("showTableHelp"), style = TvText.small)
        // Ready to type: with a TV remote, getting to the field takes several presses.
        LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
        OutlinedTextField(
            value = typed,
            onValueChange = { raw -> typed = InviteLinkCodec.roomCodeFromInput(raw) },
            placeholder = { Text(t("tableCode"), style = TvText.large) },
            textStyle = TvText.huge,
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }),
            modifier = Modifier.fillMaxWidth().focusRequester(field)
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            TextButton(onClick = onDismiss) { Text(t("cancel"), style = TvText.medium) }
            Button(onClick = submit, enabled = typed.length >= 4) { Text(t("show"), style = TvText.medium) }
        }
    }
}

@Composable
private fun TvTable(state: TvScreenState, skin: RegionalSuitSkin, onExit: () -> Unit) {
    val loc = LocalAppLocale.current.code
    fun t(key: String, vararg args: Any?) = GameplayLocalization.party(key, loc, *args)
    val table = state.table
    if (table != null) {
        // Latecomers can still join the party, and play from the next game.
        TvTableView(table, state.callouts, state.tableConnected, state.partyCode?.let { t("joinBadgeFormat", ltr(it)) }, skin)
        return
    }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
    ) {
        CatalogLocalizationRegistry.resolvePreset(state.presetId, loc)?.displayName?.let { Text(it, style = TvText.huge) }
        CircularProgressIndicator(Modifier.size(56.dp))
        Text(t("openingTable"), style = TvText.medium)
        state.tableProblem?.let { SelectableText { Text(GameplayLocalization.status(it, loc), style = TvText.small, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) } }
        // Without a party there is no host to bring the TV back here, so offer the way out.
        if (state.players.isEmpty()) TvButton(t("cancel"), onExit)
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
                fontSize = 68.sp,
                lineHeight = 72.sp,
                letterSpacing = 6.sp,
                maxLines = 1,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/** One player in the party, on the TV and on the phones. */
@Composable
fun PartyPlayerChip(name: String, isHost: Boolean, isAway: Boolean = false, onTv: Boolean = false) {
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
            if (isHost) Icon(AppIcons.EmojiEvents, contentDescription = null, modifier = Modifier.size(if (onTv) 28.dp else 20.dp))
            SelectableText {
                Text(name, style = if (onTv) TvText.large else MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
            }
            val note = when {
                isAway -> GameplayLocalization.party("away", loc)
                isHost -> GameplayLocalization.party("host", loc)
                else -> null
            }
            if (note != null) Text(note, style = if (onTv) TvText.small else MaterialTheme.typography.labelMedium)
        }
    }
}
