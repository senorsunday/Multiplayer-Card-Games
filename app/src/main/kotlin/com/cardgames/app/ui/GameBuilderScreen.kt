package com.cardgames.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.theme.keyboardFocusRing
import com.cardgames.core.catalog.BuiltGameCheck
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.model.HouseRuleAdvisor
import com.cardgames.core.model.HouseRuleFormatter
import com.cardgames.core.model.HouseRuleSpec
import com.cardgames.core.model.QrCodeMatrix
import com.cardgames.core.model.Ruleset
import com.cardgames.core.model.RulesetCodec
import kotlin.random.Random
import kotlin.time.TimeSource
import kotlinx.coroutines.delay

// The Game Builder, shared by the Android app and the web build (:web compiles this file).

/** An ID no other built game has. */
private fun newGameId(): String = "built-${Random.nextLong().toULong().toString(16)}"

/** The Player's own games, the kinds to start a new one from, and a place to paste a shared one. */
@Composable
fun GameBuilderScreen(
    games: List<Ruleset>,
    /** Stores a game; false when it couldn't be stored. */
    onSave: (Ruleset) -> Boolean,
    onDelete: (Ruleset) -> Unit,
    onEdit: (Ruleset) -> Unit,
    onPlay: (PresetMetadata, Ruleset) -> Unit,
    onBack: () -> Unit
) {
    val loc = LocalAppLocale.current.code
    var deleting by remember { mutableStateOf<Ruleset?>(null) }
    var sharing by remember { mutableStateOf<Ruleset?>(null) }

    BuilderPage(title = GameBuilder.text("title", loc), onBack = onBack) {
        item(key = "intro") {
            SelectableText { Text(GameBuilder.text("intro", loc), style = MaterialTheme.typography.bodyMedium) }
        }
        if (games.isNotEmpty()) {
            item(key = "games") {
                SettingsGroup(title = GameBuilder.text("yourGames", loc), icon = AppIcons.GridView) {
                    games.forEachIndexed { index, game ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        val kind = GameBuilder.kind(game.presetId) ?: return@forEachIndexed
                        BuiltGameRow(
                            name = GameBuilder.gameName(kind, game, loc),
                            kindName = kindName(kind, loc),
                            playable = GameBuilder.clash(game) == null,
                            onPlay = { onPlay(kind, game) },
                            onEdit = { onEdit(game) },
                            onShare = { sharing = game },
                            onDelete = { deleting = game }
                        )
                    }
                }
            }
        }
        item(key = "new") {
            SettingsGroup(title = GameBuilder.text("startFrom", loc), icon = Icons.Rounded.Add) {
                GameBuilder.kinds.forEachIndexed { index, kind ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val text = CatalogLocalizationRegistry.resolvePreset(kind.id, loc)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(kindName(kind, loc), style = MaterialTheme.typography.titleSmall)
                            Text(
                                text?.summary ?: kind.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(
                            onClick = { onEdit(GameBuilder.create(kind, newGameId(), kindName(kind, loc))) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) { Text(GameBuilder.text("build", loc)) }
                    }
                }
            }
        }
        item(key = "import") { ImportGame(onSave) }
    }

    deleting?.let { game ->
        AlertDialog(
            modifier = Modifier.keyboardFocusRing(),
            onDismissRequest = { deleting = null },
            title = { Text(GameBuilder.text("deleteTitleFormat", loc, game.displayName)) },
            text = { Text(GameBuilder.text("deleteBody", loc)) },
            confirmButton = {
                Button(onClick = { onDelete(game); deleting = null }) { Text(GameBuilder.text("delete", loc)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(GameplayLocalization.ui("cancel", loc)) } }
        )
    }
    sharing?.let { game -> ShareGameDialog(game) { sharing = null } }
}

private fun kindName(kind: PresetMetadata, loc: String): String =
    CatalogLocalizationRegistry.resolvePreset(kind.id, loc)?.displayName ?: kind.displayName

/** The frame both builder screens share: a title with a Back button over one readable column. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BuilderPage(
    title: String,
    onBack: () -> Unit,
    bottomBar: @Composable () -> Unit = {},
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    val loc = LocalAppLocale.current.code
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                title = { Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = GameplayLocalization.app("back", loc))
                    }
                }
            )
        },
        bottomBar = bottomBar
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().widthIn(max = 720.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BuiltGameRow(
    name: String,
    kindName: String,
    playable: Boolean,
    onPlay: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val loc = LocalAppLocale.current.code
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (name != kindName) {
                    Text(kindName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            OverflowMenu(
                listOf(
                    MenuAction(GameplayLocalization.ui("share", loc), Icons.Rounded.Share, onShare),
                    MenuAction(GameBuilder.text("delete", loc), Icons.Rounded.Delete, onDelete)
                )
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (playable) LabelledButton(LocalAppStrings.current.navPlay, Icons.Rounded.PlayArrow, primary = true, onClick = onPlay)
            LabelledButton(GameBuilder.text("edit", loc), Icons.Rounded.Edit, onClick = onEdit)
        }
    }
}

@Composable
private fun LabelledButton(label: String, icon: ImageVector, primary: Boolean = false, onClick: () -> Unit) {
    val content: @Composable () -> Unit = {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label)
    }
    val size = Modifier.defaultMinSize(minHeight = 48.dp)
    if (primary) Button(onClick, size) { content() } else OutlinedButton(onClick, size) { content() }
}

@Composable
private fun ImportGame(onSave: (Ruleset) -> Boolean) {
    val loc = LocalAppLocale.current.code
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    SettingsGroup(title = GameBuilder.text("importTitle", loc), icon = AppIcons.Link) {
        OutlinedTextField(
            value = code,
            onValueChange = { code = it; error = null },
            label = { Text(GameplayLocalization.ui("pasteShareCodeLabel", loc)) },
            isError = error != null,
            supportingText = { Text(error ?: GameBuilder.text("importHelp", loc)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (code.isNotBlank()) {
            OutlinedButton(
                onClick = {
                    when (val sent = GameBuilder.import(code, newGameId())) {
                        is GameBuilder.Import.Game -> if (onSave(sent.ruleset)) code = "" else error = GameBuilder.text("saveFailed", loc)
                        GameBuilder.Import.CatalogGame -> error = GameBuilder.text("importCatalogGame", loc)
                        GameBuilder.Import.Unreadable -> error = GameplayLocalization.ui("invalidShareCodeError", loc)
                    }
                },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text(GameBuilder.text("importButton", loc)) }
        }
    }
}

@Composable
private fun ShareGameDialog(game: Ruleset, onDismiss: () -> Unit) {
    val loc = LocalAppLocale.current.code
    val clipboard = LocalClipboardManager.current
    val code = remember(game) { RulesetCodec.toShareCode(game) }
    var copied by remember { mutableStateOf(false) }
    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text(GameBuilder.text("shareTitleFormat", loc, game.displayName)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(GameBuilder.text("shareHelp", loc), style = MaterialTheme.typography.bodyMedium)
                if (code.encodeToByteArray().size <= QrCodeMatrix.MAX_BYTE_CAPACITY) {
                    QrCodeView(payload = code, caption = game.displayName, sizeDp = 230.dp)
                }
                SelectableText { Text(code, style = MaterialTheme.typography.bodySmall, maxLines = 6, overflow = TextOverflow.Ellipsis) }
            }
        },
        confirmButton = {
            Button(onClick = { clipboard.setText(AnnotatedString(code)); copied = true }) {
                Text(GameplayLocalization.web(if (copied) "copied" else "copy", loc))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(GameplayLocalization.ui("close", loc)) } }
    )
}

/**
 * Puts one game together, part by part. What the Player changes is stored as they go, so leaving the screen any way
 * keeps it; a game nobody touched is never stored.
 */
@Composable
fun GameEditorScreen(
    game: Ruleset,
    onSave: (Ruleset) -> Boolean,
    onPlay: (PresetMetadata, Ruleset, seatCount: Int) -> Unit,
    onBack: () -> Unit
) {
    val loc = LocalAppLocale.current.code
    val kind = remember(game.presetId) { GameBuilder.kind(game.presetId) } ?: return
    val groups = remember(kind.id) { GameBuilder.groups(kind) }
    var name by remember(game.id) { mutableStateOf(game.displayName) }
    var rules by remember(game.id) { mutableStateOf(GameBuilder.clean(game)!!) }
    var stored by remember(game.id) { mutableStateOf(rules) }
    var saveFailed by remember(game.id) { mutableStateOf(false) }
    var seatCount by remember(game.id) { mutableStateOf(kind.recommendedPlayers.first()) }
    var sharing by remember { mutableStateOf(false) }

    val draft = rules.copy(displayName = GameBuilder.cleanName(name) ?: kindName(kind, loc))
    fun store() {
        if (draft == stored) return
        saveFailed = !onSave(draft)
        if (!saveFailed) stored = draft
    }
    // Waits for a pause in the typing; leaving before that stores the draft too.
    LaunchedEffect(draft) { delay(500); store() }
    val storeNow by rememberUpdatedState(::store)
    DisposableEffect(game.id) { onDispose { storeNow() } }

    val problems = remember(draft, seatCount, loc) { HouseRuleAdvisor.review(kind, draft, seatCount, loc).filter { it.blocking }.map { it.message } }
    BuilderPage(
        title = draft.displayName,
        onBack = onBack,
        bottomBar = {
            LobbyStartBar(
                label = LocalAppStrings.current.navPlay,
                enabled = problems.isEmpty(),
                problems = problems,
                onStart = {
                    saveFailed = !onSave(draft)
                    if (!saveFailed) stored = draft
                    onPlay(kind, draft, seatCount)
                },
                modifier = Modifier.navigationBarsPadding()
            )
        }
    ) {
        item(key = "name") {
            SettingsGroup(title = kindName(kind, loc), description = CatalogLocalizationRegistry.resolvePreset(kind.id, loc)?.summary) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(GameBuilder.MAX_NAME_LENGTH) },
                    label = { Text(GameBuilder.text("nameLabel", loc)) },
                    isError = saveFailed,
                    supportingText = { Text(GameBuilder.text(if (saveFailed) "saveFailed" else "savedAsYouGo", loc)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        items(groups, key = { it.id }) { group ->
            SettingsGroup(title = GameBuilder.text(group.id, loc)) {
                group.parts.forEach { part ->
                    HouseRuleControl(part, rules.stringRule(part.key, part.defaultValue), partDescription(kind, part, loc)) { value ->
                        rules = rules.withHouseRule(part.key, value)
                    }
                }
            }
        }
        item(key = "test") {
            AiTest(kind, draft, seatCount, possible = problems.isEmpty(), onSeatCountChange = { seatCount = it })
        }
        item(key = "share") {
            OutlinedButton(onClick = { sharing = true }, modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(GameplayLocalization.ui("share", loc))
            }
        }
    }
    if (sharing) ShareGameDialog(draft) { sharing = false }
}

/** What a part does, and the catalog game it is taken from. */
private fun partDescription(kind: PresetMetadata, part: HouseRuleSpec, loc: String): String {
    val source = GameBuilder.sourceOf(kind.id, part.key)?.let { CatalogLocalizationRegistry.resolvePreset(it, loc)?.displayName }
    return listOfNotNull(
        HouseRuleFormatter.formatRuleDescription(part, loc),
        source?.let { GameBuilder.text("takenFromFormat", loc, it) }
    ).joinToString("\n")
}

/** Lets AI Players play the game among themselves, to see that its parts work together. */
@Composable
private fun AiTest(kind: PresetMetadata, game: Ruleset, seatCount: Int, possible: Boolean, onSeatCountChange: (Int) -> Unit) {
    val loc = LocalAppLocale.current.code
    // The name makes no difference to the game, so typing one keeps the result.
    val key = listOf(game.id, game.houseRules, seatCount)
    var check by remember(key) { mutableStateOf<BuiltGameCheck?>(null) }
    var dealsDone by remember(key) { mutableStateOf(0) }
    var finished by remember(key) { mutableStateOf(false) }
    LaunchedEffect(check) {
        val running = check ?: return@LaunchedEffect
        while (!finished) {
            // A few milliseconds of play in every frame, so the screen stays responsive on one thread.
            withFrameNanos { }
            val started = TimeSource.Monotonic.markNow()
            while (running.step(1) && started.elapsedNow().inWholeMilliseconds < 10) Unit
            dealsDone = running.dealsDone
            finished = running.finished
        }
    }
    SettingsGroup(title = GameBuilder.text("testTitle", loc), icon = AppIcons.SmartToy, description = GameBuilder.text("testHelp", loc)) {
        NumberStepper(
            label = LocalAppStrings.current.playersFilter,
            value = seatCount,
            range = kind.minPlayers..kind.maxPlayers,
            onChange = onSeatCountChange,
            decreaseLabel = GameplayLocalization.ui("fewerPlayers", loc),
            increaseLabel = GameplayLocalization.ui("morePlayers", loc)
        )
        val running = check
        if (running != null) {
            Column(
                Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (finished) {
                    val worked = running.problem == null
                    Text(
                        text = when (running.problem) {
                            null -> GameBuilder.text("testWorkedFormat", loc, running.dealsDone, running.movesPerDeal)
                            BuiltGameCheck.Problem.BROKEN -> GameBuilder.text("testBroken", loc)
                            BuiltGameCheck.Problem.ENDLESS -> GameBuilder.text("testEndless", loc)
                            BuiltGameCheck.Problem.POINTLESS -> GameBuilder.text("testPointless", loc)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (worked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                } else {
                    Text(GameBuilder.text("testRunningFormat", loc, dealsDone + 1, running.deals), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (!finished) LinearProgressIndicator(progress = { dealsDone.toFloat() / running.deals }, modifier = Modifier.fillMaxWidth())
        }
        if (running == null) {
            FilledTonalButton(
                onClick = { check = BuiltGameCheck(game, seatCount) },
                enabled = possible,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text(GameBuilder.text("testStart", loc)) }
        }
    }
}
