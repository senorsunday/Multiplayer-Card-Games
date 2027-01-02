package com.cardgames.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.cardgames.app.ui.theme.LocalHighContrast
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.deck.Card
import com.cardgames.core.engine.DealSummary
import com.cardgames.core.engine.RevealedSeatCards
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.games.GameRegistry
import com.cardgames.core.model.LearnerOverlayConfig
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.model.Seat
import com.cardgames.core.table.ShownCallout
import com.cardgames.core.table.TableStory
import kotlinx.coroutines.delay

// The table as a TV shows it (docs/adr/0004). Nobody can scroll or tap here, so everything is sized to
// fit the screen, and nothing is smaller than TvText.small (:web compiles this file).

/** Text sizes for a screen seen from across a room, on [TvScreen]'s 400dp-high canvas. */
internal object TvText {
    val huge: TextStyle @Composable get() = MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
    val large: TextStyle @Composable get() = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold)
    val medium: TextStyle @Composable get() = MaterialTheme.typography.titleMedium.copy(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold)
    val small: TextStyle @Composable get() = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
}

@Composable
internal fun TvTableView(
    table: TableUiSnapshot,
    callouts: List<ShownCallout>,
    connected: Boolean,
    /** The party's code, for latecomers; null when there is no party. */
    joinLabel: String?,
    skin: RegionalSuitSkin
) {
    val loc = LocalAppLocale.current.code
    val result = table.lastDealSummary.takeIf { table.dealComplete }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                GameBuilder.gameName(table.preset, table.ruleset, loc),
                style = TvText.large,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = if (TableStory.trumpToName(table) == null && table.currentPotChips == null) 330.dp else 250.dp).semantics { heading() }
            )
            ShrinkToFit(Modifier.weight(1f).fillMaxHeight()) { TableFacts(table, skin) }
            if (joinLabel != null) Text(joinLabel, style = TvText.medium, color = MaterialTheme.colorScheme.primary, maxLines = 1)
        }
        StatusLine(
            when {
                !connected -> GameplayLocalization.party("hostReconnecting", loc)
                result != null -> table.matchWinnerHeadline ?: result.headline
                else -> table.statusBanner
            },
            problem = !connected,
            won = result != null
        )
        if (result != null) {
            // The result lists every Player's total, so it takes the seats' place too.
            Felt(Modifier.weight(1f).fillMaxWidth(), callouts, table.seats) { ShrinkToFit(Modifier.fillMaxSize()) { DealResult(result, skin) } }
        } else {
            if (table.partnershipScores.isNotEmpty()) TeamScores(table.partnershipScores)
            Felt(Modifier.weight(1f).fillMaxWidth(), callouts, table.seats) { Centre(table, skin) }
            SeatTiles(table)
        }
    }
}

@Composable
private fun StatusLine(text: String, problem: Boolean, won: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (problem) colors.errorContainer else if (won) colors.primaryContainer else colors.secondaryContainer,
        contentColor = if (problem) colors.onErrorContainer else if (won) colors.onPrimaryContainer else colors.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        // Long messages (a problem, or a wordier language) get smaller before they get cut off.
        ShrinkToFit(Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (won && !problem) Icon(AppIcons.EmojiEvents, contentDescription = null, tint = colors.tertiary, modifier = Modifier.size(28.dp))
                Text(text, style = TvText.large)
            }
        }
    }
}

/** Each side's score, by its Players' names: "Team A (Ana & Ben)" says no more than "Ana & Ben" does. */
@Composable
private fun TeamScores(teams: List<Pair<String, Int>>) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        teams.forEach { (team, points) ->
            Surface(shape = MaterialTheme.shapes.small, color = colors.surfaceContainerHigh, contentColor = colors.onSurface, modifier = Modifier.weight(1f)) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 2.dp).semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(team.substringAfter("(").substringBeforeLast(")"), style = TvText.small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("$points", style = TvText.medium, maxLines = 1)
                }
            }
        }
    }
}

/** What everyone at the table can see besides the cards: pot, trump, pass direction, blinds, target. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TableFacts(table: TableUiSnapshot, skin: RegionalSuitSkin) {
    val loc = LocalAppLocale.current.code
    val colors = MaterialTheme.colorScheme
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (!table.dealComplete) table.currentPotChips?.let {
            Fact(GameplayLocalization.tableUi("potPlayChipsFormat", loc, it), colors.tertiaryContainer, colors.onTertiaryContainer)
        }
        TableStory.trumpToName(table)?.let { trump ->
            Fact(GameplayLocalization.tableUi("trumpIndicatorFormat", loc, GameplayLocalization.suitName(trump, loc))) {
                SuitEmblemIcon(iconKey = SuitVectorIcons.iconKeyForSuit(trump, skin), tint = colors.primary, size = 20.dp)
            }
        }
        table.heartsPassDirection?.let { Fact("⇄ $it") }
        val blind = table.currentStartingBet
        if (blind != null && table.blindLevel > 1) Fact(GameplayLocalization.tableUi("blindLevelFormat", loc, table.blindLevel, blind))
        (table.matchTargetScore ?: table.cribbageTargetScore)?.let { Fact(GameplayLocalization.tableUi("targetFormat", loc, it)) }
    }
}

@Composable
private fun Fact(
    text: String,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    icon: (@Composable () -> Unit)? = null
) {
    Surface(shape = MaterialTheme.shapes.small, color = color, contentColor = contentColor) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            icon?.invoke()
            Text(text, style = TvText.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---- Seats ----------------------------------------------------------------------------------

@Composable
private fun SeatTiles(table: TableUiSnapshot) {
    val perRow = when {
        table.seats.size <= 5 -> table.seats.size
        table.seats.size <= 12 -> (table.seats.size + 1) / 2
        else -> (table.seats.size + 2) / 3
    }.coerceAtLeast(1)
    val rows = table.seats.chunked(perRow)
    val statuses = seatStatuses(table, LocalAppLocale.current.code)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { SeatTile(table, it, statuses[it.seatIndex], statuses.isNotEmpty(), compact = rows.size > 1, Modifier.weight(1f)) }
                // A short last row keeps the same tile width.
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Each seat's note (tricks, points, folded...), without the chips and card count its tile shows anyway. */
private fun seatStatuses(table: TableUiSnapshot, loc: String): Map<Int, String> = buildMap {
    table.visibleSeatCards.forEach { seat ->
        val shown = setOfNotNull(
            table.seatHandCounts[seat.seatIndex]?.let { GameplayLocalization.tableUi("seatCardCountFormat", loc, it) }
        )
        val chips = table.seatChipStacks[seat.seatIndex]?.toString()
        val parts = seat.statusNote.orEmpty().split(NOTE_SEPARATOR).map { it.trim() }
            .filter { part -> part.isNotEmpty() && part !in shown && (chips == null || chips !in part.split(" ")) }
        if (parts.isNotEmpty()) put(seat.seatIndex, parts.joinToString(" · "))
    }
}

private val NOTE_SEPARATOR = Regex(" [·•] |, ")

@Composable
private fun SeatTile(table: TableUiSnapshot, seat: Seat, status: String?, anyStatus: Boolean, compact: Boolean, modifier: Modifier) {
    val uiLoc = LocalAppLocale.current.code
    val loc = LocalAppLocale.current.code
    val colors = MaterialTheme.colorScheme
    val at = seat.seatIndex
    val out = at in table.eliminatedSeats
    val active = at == TableStory.seatToPlay(table) && !out
    val chips = table.seatChipStacks[at]
    // The team's score is shown above, and it is the one that counts.
    val inTeam = table.partnershipScores.isNotEmpty()
    val score = when {
        out -> GameplayLocalization.app("eliminated", uiLoc)
        chips != null -> "${chips}c"
        // Points already won this Deal (Go Fish books) count right away.
        else -> "${(table.cumulativeScores[at] ?: 0) + (table.liveDealScores[at] ?: 0)}"
    }
    val note = when {
        out -> null
        at in table.botHeldSeats -> GameplayLocalization.tableUi("botHoldingShort", loc)
        // One line has room for one of the two.
        inTeam && status != null -> status
        compact && status != null -> status.substringBefore(" · ")
        (table.seatStreetBets[at] ?: 0L) > 0L -> GameplayLocalization.tableUi("betFormat", loc, table.seatStreetBets[at])
        // Chips leave no room for it on the same line, and the status says as much.
        chips != null && status != null -> null
        else -> table.seatHandCounts[at]?.let { GameplayLocalization.tableUi("seatCardCountFormat", loc, it) }
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (active) colors.primary else colors.surfaceContainerHigh,
        contentColor = if (active) colors.onPrimary else if (out) colors.onSurfaceVariant else colors.onSurface,
        border = if (active) null else cardBorderStroke(),
        modifier = modifier.semantics(mergeDescendants = true) {
            stateDescription = if (out) GameplayLocalization.app("eliminated", uiLoc) else if (active) GameplayLocalization.app("activeTurn", uiLoc) else GameplayLocalization.app("waiting", uiLoc)
        }
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = if (compact) 4.dp else 7.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (at == table.dealerSeatIndex && !out) {
                    Surface(shape = MaterialTheme.shapes.small, color = colors.tertiary, contentColor = colors.onTertiary) {
                        Text("D", style = TvText.small.copy(fontWeight = FontWeight.ExtraBold), modifier = Modifier.padding(horizontal = 6.dp))
                    }
                }
                Text(
                    seat.displayName,
                    style = if (compact) TvText.small.copy(fontWeight = FontWeight.Bold) else TvText.medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!inTeam || out) Text(score, style = if (compact) TvText.medium else TvText.large, maxLines = 1)
                if (note != null) Text(note, style = TvText.small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), textAlign = if (inTeam) TextAlign.Start else TextAlign.End)
            }
            // One line for every tile as soon as one needs it, so that they stay the same height.
            if (!compact && !inTeam && anyStatus) Text(status.takeUnless { out }.orEmpty(), style = TvText.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---- The middle of the table ------------------------------------------------------------------

@Composable
private fun Felt(modifier: Modifier, callouts: List<ShownCallout>, seats: List<Seat>, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val contrast = LocalHighContrast.current
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier
            .clip(shape)
            .background(
                if (contrast) SolidColor(colors.surface)
                else Brush.radialGradient(listOf(colors.primaryContainer.copy(alpha = 0.55f), colors.surfaceContainerLow))
            )
            .border(if (contrast) 2.dp else 1.dp, colors.outlineVariant, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        content()
        CalloutBubbles(callouts, seats, TvText.medium, Modifier.align(Alignment.TopCenter))
    }
}

@Composable
private fun Centre(table: TableUiSnapshot, skin: RegionalSuitSkin) {
    var seatCards = table.visibleSeatCards.filter { it.cards.isNotEmpty() }
    var tableCards = table.tableCards
    // A trick's cards are listed twice, on the table and by seat. Once is enough: with the Players' names,
    // unless a seat also has a whole hand open (a Dummy), which would make the trick hard to find.
    if (seatCards.all { it.cards.size <= 2 }) {
        val shown = seatCards.flatMapTo(HashSet()) { seat -> seat.cards.map { it.id } }
        tableCards = tableCards.filter { it.id !in shown }
    } else {
        val shown = tableCards.mapTo(HashSet()) { it.id }
        seatCards = seatCards.map { seat -> seat.copy(cards = seat.cards.filter { it.id !in shown }) }.filter { it.cards.isNotEmpty() }
    }
    // Cards that keep their places, as in Golf, lie in their grid.
    val grid = GameRegistry.handColumns(table.preset.id, table.ruleset)?.takeIf { columns -> seatCards.any { it.cards.size > columns } }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                tableCards.isNotEmpty() && seatCards.isNotEmpty() -> Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    val longest = grid ?: seatCards.maxOf { it.cards.size }
                    val seatWidth = seatCards.size * (1 + (longest - 1) * MIN_CARD_SHOWN)
                    val share = (tableCards.size / (tableCards.size + seatWidth)).coerceIn(0.2f, 0.6f)
                    TableCards(table, tableCards, skin, Modifier.weight(share).fillMaxHeight())
                    SeatCards(seatCards, skin, Modifier.weight(1 - share).fillMaxHeight(), grid)
                }
                tableCards.isNotEmpty() -> TableCards(table, tableCards, skin, Modifier.fillMaxSize())
                seatCards.isNotEmpty() -> SeatCards(seatCards, skin, Modifier.fillMaxSize(), grid)
                table.lastCompletedTrickCards.isNotEmpty() -> LastTrick(table, skin)
                else -> Text(LocalAppStrings.current.tableClear, style = TvText.large, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LatestEvent(table)
    }
}

/** The last thing that happened. A notable event (a sweep, a finished book) is shown larger for a while. */
@Composable
private fun LatestEvent(table: TableUiSnapshot) {
    val popup = table.latestPopup
    var seenPopup by remember(table.matchId) { mutableStateOf<Long?>(null) }
    LaunchedEffect(popup?.id) {
        delay(5_000)
        seenPopup = popup?.id
    }
    if (popup != null && popup.id != seenPopup) {
        Text(
            listOf(popup.title, popup.detail).filter { it.isNotBlank() }.joinToString(" • "),
            style = TvText.medium,
            color = MaterialTheme.colorScheme.tertiary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
    } else table.recentLog.lastOrNull()?.let {
        Text(
            it,
            style = TvText.small,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun LastTrick(table: TableUiSnapshot, skin: RegionalSuitSkin) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        table.lastCompletedTrickLabel?.let {
            Text(it, style = TvText.small, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val plays = table.lastCompletedTrickCards
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val width = min((maxWidth - 8.dp * (plays.size - 1)) / plays.size, (maxHeight - 24.dp) / WindowLayout.CARD_ASPECT)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                plays.forEach { (player, card) ->
                    Column(Modifier.widthIn(max = width), horizontalAlignment = Alignment.CenterHorizontally) {
                        TvCard(card, skin, width)
                        Text(player, style = TvText.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** [cards] of the middle of the [table]: each pile as one, with what it is, where the game has piles. */
@Composable
private fun TableCards(table: TableUiSnapshot, cards: List<Card>, skin: RegionalSuitSkin, modifier: Modifier) {
    if (table.tablePiles.isEmpty()) return CardGroup(cards, skin, modifier)
    val shown = cards.mapTo(HashSet()) { it.id }
    val groups = TableStory.played(table).mapIndexedNotNull { i, group ->
        group.cards.filter { it.id in shown }.takeIf { it.isNotEmpty() }?.let { RevealedSeatCards(i, group.label ?: group.displayName.orEmpty(), it) }
    }
    SeatCards(groups, skin, modifier)
}

/** Cards face up in the middle, in as many rows as makes them largest. */
@Composable
private fun CardGroup(cards: List<Card>, skin: RegionalSuitSkin, modifier: Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val gap = 8.dp
        fun widthWith(rows: Int): Dp {
            val perRow = (cards.size + rows - 1) / rows
            return min(
                (maxWidth - gap * (perRow - 1)) / perRow,
                (maxHeight - gap * (rows - 1)) / rows / WindowLayout.CARD_ASPECT
            )
        }
        val rows = (1..cards.size).maxBy { widthWith(it).value }
        val width = widthWith(rows).coerceAtLeast(1.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap)) {
            cards.chunked((cards.size + rows - 1) / rows).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) { row.forEach { TvCard(it, skin, width) } }
            }
        }
    }
}

/** Each Player's own face-up cards (melds, up-cards, books), in the arrangement that makes them largest; [grid] cards to a line. */
@Composable
private fun SeatCards(rows: List<RevealedSeatCards>, skin: RegionalSuitSkin, modifier: Modifier, grid: Int? = null) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val gap = 10.dp
        val label = 22.dp
        val longest = rows.maxOf { it.cards.size }.coerceAtLeast(1)
        val most = grid ?: longest
        val high = (longest + most - 1) / most
        // Cards in a long row overlap, down to showing the corner of each.
        fun widthWith(columns: Int): Dp {
            val lines = (rows.size + columns - 1) / columns
            val blockWidth = (maxWidth - gap * (columns - 1)) / columns
            val blockHeight = (maxHeight - gap * (lines - 1)) / lines - label
            return min(blockWidth / (1 + (most - 1) * MIN_CARD_SHOWN), (blockHeight - LINE_GAP * (high - 1)) / high / WindowLayout.CARD_ASPECT)
        }
        val columns = (1..rows.size).maxBy { widthWith(it).value }
        val width = widthWith(columns)
        if (width < SMALLEST_CARD) {
            ShrinkToFit(Modifier.fillMaxSize()) { CrowdedSeatCards(rows, skin) }
            return@BoxWithConstraints
        }
        val blockWidth = (maxWidth - gap * (columns - 1)) / columns
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            rows.chunked(columns).forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    line.forEach { seat ->
                        Column(Modifier.widthIn(min = blockWidth, max = blockWidth), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                seat.displayName,
                                style = TvText.small,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.height(label)
                            )
                            val n = seat.cards.size.coerceAtMost(most)
                            val spacing = if (n < 2) 0.dp else min(6.dp, (blockWidth - width * n) / (n - 1))
                            Column(verticalArrangement = Arrangement.spacedBy(LINE_GAP)) {
                                seat.cards.chunked(most).forEach { line ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(spacing)) { line.forEach { TvCard(it, skin, width) } }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Many cards (stud hands, melds): only what each card is, large, in place of a small picture of it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CrowdedSeatCards(rows: List<RevealedSeatCards>, skin: RegionalSuitSkin) {
    // A seat's melds arrive as one row each.
    val seats = rows.groupBy { it.seatIndex }.values.toList()
    val lines = seats.chunked(if (seats.size > 4) (seats.size + 1) / 2 else seats.size)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        lines.forEach { line ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                line.forEach { melds ->
                    Column(Modifier.weight(melds.sumOf { it.cards.size }.coerceAtLeast(3).toFloat()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(melds.first().displayName, style = TvText.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            melds.forEach { meld ->
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    meld.cards.forEach { MiniCard(it, skin) }
                                }
                            }
                        }
                    }
                }
                if (lines.size > 1) repeat(lines.first().size - line.size) { Spacer(Modifier.weight(3f)) }
            }
        }
    }
}

/** A card's rank and suit side by side, for where a whole card would be too small to read. */
@Composable
private fun MiniCard(card: Card, skin: RegionalSuitSkin) {
    val uiLoc = LocalAppLocale.current.code
    val visual = CardVisualMapper.resolve(card, skin, LearnerOverlayConfig())
    val ink = Color(visual.accentColorHex)
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = Color(0xFFFFFDF8),
        contentColor = ink,
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = spokenCardLabel(card, visual, uiLoc) }
    ) {
        Row(Modifier.height(26.dp).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(1.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(visual.cornerRank, style = TvText.medium.copy(fontWeight = FontWeight.Bold), maxLines = 1)
            SuitEmblemIcon(iconKey = visual.suitIconKey, tint = ink, size = 17.dp)
        }
    }
}

/** Below this width a card's corner is too small to read on a TV. */
private val SMALLEST_CARD = 46.dp

/** The least of a card that may show in an overlapping row, as a share of its width. */
/** Between two lines of a Player's grid. */
private val LINE_GAP = 4.dp

private const val MIN_CARD_SHOWN = 0.42f

@Composable
private fun TvCard(card: Card, skin: RegionalSuitSkin, width: Dp) {
    val density = LocalDensity.current
    // The card's own large-text corners.
    CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
        ProceduralCardView(card = card, skin = skin, width = width, height = width * WindowLayout.CARD_ASPECT)
    }
}

// ---- After the Deal ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DealResult(summary: DealSummary, skin: RegionalSuitSkin) {
    val loc = LocalAppLocale.current.code
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val groups = listOf(summary.boardLabel to summary.boardCards, summary.extraCardsLabel to summary.extraCards).filter { it.second.isNotEmpty() }
        if (groups.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            for ((label, cards) in groups) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    label?.let { Text(it, style = TvText.small, color = colors.onSurfaceVariant) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { cards.take(10).forEach { TvCard(it, skin, 50.dp) } }
                }
            }
        }
        val columns = if (summary.rows.size > 4) 2 else 1
        // Shown winner first, down each column.
        val ranked = summary.rows.sortedByDescending { it.isWinner }
        val perColumn = (ranked.size + columns - 1) / columns
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ranked.chunked(perColumn).forEach { column ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    column.forEach { row ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (row.isWinner) colors.primaryContainer else colors.surfaceContainerHigh,
                            contentColor = if (row.isWinner) colors.onPrimaryContainer else colors.onSurface,
                            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
                        ) {
                            val cards = row.revealedCards.takeIf { it.size <= 5 }.orEmpty()
                            val description: @Composable () -> Unit = {
                                row.handDescription?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = TvText.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            // In two columns the cards would leave no room for the name beside them.
                            val cardsBelow = cards.isNotEmpty() && perColumn < ranked.size
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(row.displayName, style = TvText.medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (!cardsBelow) description()
                                    }
                                    if (!cardsBelow) ResultCards(cards, skin)
                                    Text(if (row.dealDelta > 0) "+${row.dealDelta}" else "${row.dealDelta}", style = TvText.medium, maxLines = 1, softWrap = false)
                                    Text("${row.newTotal}", style = TvText.large, maxLines = 1, softWrap = false)
                                }
                                if (cardsBelow) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        ResultCards(cards, skin)
                                        Box(Modifier.align(Alignment.CenterVertically)) { description() }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Text(
            GameplayLocalization.tableUi("totalColFormat", loc, summary.unitLabel),
            style = TvText.small,
            color = colors.onSurfaceVariant,
            modifier = Modifier.align(Alignment.End)
        )
    }
}

@Composable
private fun ResultCards(cards: List<Card>, skin: RegionalSuitSkin) {
    if (cards.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { cards.forEach { MiniCard(it, skin) } }
}

// ---- Fitting ----------------------------------------------------------------------------------

private val SHRINK_STEPS = floatArrayOf(1f, 0.88f, 0.76f, 0.66f, 0.57f, 0.49f, 0.42f)

/** Shows [content] at full size if it fits the height it is given, and otherwise as large as does fit. */
@Composable
internal fun ShrinkToFit(modifier: Modifier = Modifier, alignment: Alignment = Alignment.Center, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    SubcomposeLayout(modifier) { constraints ->
        fun measure(step: Float) = subcompose(step) {
            CompositionLocalProvider(LocalDensity provides Density(density.density * step, density.fontScale)) { Box { content() } }
        }.first().measure(Constraints(maxWidth = constraints.maxWidth))
        val placeable = SHRINK_STEPS.dropLast(1).firstNotNullOfOrNull { step -> measure(step).takeIf { it.height <= constraints.maxHeight } }
            ?: measure(SHRINK_STEPS.last())
        val width = placeable.width.coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = placeable.height.coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            placeable.place(
                alignment.align(
                    IntSize(placeable.width, placeable.height),
                    IntSize(width, height),
                    layoutDirection
                )
            )
        }
    }
}
