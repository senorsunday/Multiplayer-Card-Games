package com.cardgames.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.BalanceHouseRules
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.model.HouseRuleAdvisor
import com.cardgames.core.model.HouseRuleFormatter
import com.cardgames.core.model.HouseRuleGroup
import com.cardgames.core.model.HouseRuleGrouper
import com.cardgames.core.model.HouseRuleSpec
import com.cardgames.core.model.HouseRuleTransformationCatalog
import com.cardgames.core.model.Ruleset

// The parts of a lobby the Android app and the web build share (:web compiles this file).

/** House rules that change play for [preset]; the poker bankruptcy rule sits with the chips instead. */
fun lobbyHouseRules(preset: PresetMetadata): List<HouseRuleSpec> =
    HouseRuleAdvisor.visibleSpecs(preset)
        .filterNot { preset.familyId == PokerVyingEngine.FAMILY_ID && it.key == "bankruptcyMode" }

/** How many of [specs] differ from the rules [preset] is normally played with. */
fun changedHouseRuleCount(preset: PresetMetadata, specs: List<HouseRuleSpec>, ruleset: Ruleset): Int =
    specs.count {
        ruleset.stringRule(it.key, it.defaultValue) != preset.defaultRuleset.stringRule(it.key, it.defaultValue)
    }

/** Every house rule for [preset] in one folded group: a switch for on/off, a choice for the rest. */
@Composable
fun HouseRulesGroup(
    preset: PresetMetadata,
    ruleset: Ruleset,
    onRulesetChange: (Ruleset) -> Unit,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = false,
    locked: Boolean = false
) {
    val loc = LocalAppLocale.current.code
    val specs = remember(preset.id) { lobbyHouseRules(preset) }
    if (specs.isEmpty()) return
    val groups = remember(specs) { HouseRuleGrouper.group(specs) }
    val changed = changedHouseRuleCount(preset, specs, ruleset)
    ExpandableSettingsGroup(
        title = "${LocalAppStrings.current.houseRules} (${specs.size})",
        icon = AppIcons.Tune,
        summary = if (changed == 0) {
            GameplayLocalization.balance("legendStandard", loc)
        } else {
            GameplayLocalization.ui("changedCountFormat", loc, changed)
        },
        emphasized = changed > 0,
        initiallyExpanded = initiallyExpanded,
        locked = locked,
        modifier = modifier
    ) {
        groups.forEachIndexed { index, group ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            HouseRuleGroupControls(preset, group, ruleset, onRulesetChange)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HouseRuleGroupControls(
    preset: PresetMetadata,
    group: HouseRuleGroup,
    ruleset: Ruleset,
    onRulesetChange: (Ruleset) -> Unit
) {
    val loc = LocalAppLocale.current.code
    val asToggles = group.useNamedToggleButtons && group.specs.all { HouseRuleGrouper.isBooleanSpec(it) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val subtitle = HouseRuleFormatter.formatGroupSubtitle(group, loc)
        HintLabel(
            label = HouseRuleFormatter.formatGroupTitle(group, loc),
            description = if (asToggles) {
                (listOf(subtitle) + group.specs.map {
                    "${HouseRuleFormatter.formatShortButtonLabel(it, loc)}: ${HouseRuleFormatter.formatRuleDescription(it, loc)}"
                }).joinToString("\n")
            } else {
                subtitle
            },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            isHeading = true
        )
        if (asToggles) {
            // Several can be on at once (named wild cards, slap patterns), so these stay chips.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (spec in group.specs) {
                    val on = ruleset.stringRule(spec.key, spec.defaultValue) == "true"
                    FilterChip(
                        selected = on,
                        onClick = { onRulesetChange(ruleset.withHouseRule(spec.key, (!on).toString())) },
                        enabled = !LocalSettingsLocked.current,
                        leadingIcon = if (on) {
                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                        label = { Text(HouseRuleFormatter.formatShortButtonLabel(spec, loc)) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).spokenAsToggle(on)
                    )
                }
            }
        }
        for (spec in group.specs) {
            val current = ruleset.stringRule(spec.key, spec.defaultValue)
            val note = HouseRuleTransformationCatalog.hintForRuleRow(preset, spec, current)?.reason
            // Active now: say so. Otherwise it's only a hint about what the rule could do.
            val transforms = HouseRuleTransformationCatalog.ruleSubtextForValue(preset, spec.key, current) != null
            if (!asToggles) {
                val description = listOfNotNull(
                    HouseRuleFormatter.formatRuleDescription(spec, loc).takeIf { it.isNotBlank() },
                    HouseRuleFormatter.explainSelection(spec, current, loc).takeIf { it.isNotBlank() },
                    note?.takeIf { !transforms }?.let { GameplayLocalization.ui("variantNoteFormat", loc, it) }
                ).distinct().joinToString("\n")
                HouseRuleControl(spec, current, description) { onRulesetChange(ruleset.withHouseRule(spec.key, it)) }
            }
            if (note != null && transforms) {
                SelectableText {
                    Text(
                        text = GameplayLocalization.ui("activeVariantFormat", loc, note),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }
    }
}

/**
 * One house rule on its own: a switch for on/off, a choice for the rest. [explainOptions] spells out every option in
 * the menu, even where that only repeats the rule's description.
 */
@Composable
fun HouseRuleControl(spec: HouseRuleSpec, current: String, description: String?, explainOptions: Boolean = true, onChange: (String) -> Unit) {
    val loc = LocalAppLocale.current.code
    val rule = HouseRuleFormatter.formatRuleDescription(spec, loc)
    if (HouseRuleGrouper.isBooleanSpec(spec)) {
        AccessibleSwitchRow(
            title = HouseRuleFormatter.formatRuleTitle(spec, loc),
            subtitle = description,
            checked = current == "true",
            onCheckedChange = { onChange(it.toString()) }
        )
    } else if (spec.allowedValues.isNotEmpty()) {
        ChoiceField(
            label = HouseRuleFormatter.formatRuleTitle(spec, loc),
            options = spec.allowedValues,
            selected = current,
            optionLabel = { HouseRuleFormatter.formatOptionLabel(spec, it, loc) },
            optionDescription = { value -> HouseRuleFormatter.explainSelection(spec, value, loc).takeIf { explainOptions || !it.endsWith(rule) } },
            onSelect = onChange,
            description = description
        )
    }
}

/** How long each turn may take. */
@Composable
fun TurnTimerField(ruleset: Ruleset, onRulesetChange: (Ruleset) -> Unit, description: String? = null) {
    val loc = LocalAppLocale.current.code
    val timer = ruleset.turnTimer
    ChoiceField(
        label = GameplayLocalization.ui("turnTimerLabel", loc),
        options = BalanceHouseRules.TURN_TIMER_CHOICES,
        selected = if (timer.enabled) timer.secondsPerTurn else 0,
        optionLabel = { if (it == 0) GameplayLocalization.ui("timerOff", loc) else "${it}s" },
        onSelect = { secs ->
            onRulesetChange(
                ruleset.copy(turnTimer = timer.copy(enabled = secs > 0, secondsPerTurn = if (secs > 0) secs else 30))
            )
        },
        description = description
    )
}

/**
 * One Seat of the table roster: its number, the Player's name, and whether a Human or a Bot sits there.
 * [below] adds the Seat's own settings, such as its connection.
 */
@Composable
fun SeatRosterRow(
    seatIndex: Int,
    name: String,
    isAi: Boolean,
    onNameChange: (String) -> Unit,
    onShuffleBotName: () -> Unit,
    onSetAi: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    isHost: Boolean = false,
    below: (@Composable () -> Unit)? = null
) {
    val loc = LocalAppLocale.current.code
    val seatLabel = GameplayLocalization.ui("playerNumberFormat", loc, seatIndex + 1)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (isAi) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = cardBorderStroke(),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.defaultMinSize(minHeight = 56.dp).padding(start = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onShuffleBotName, modifier = Modifier.size(48.dp)) {
                            Icon(
                                AppIcons.Shuffle,
                                contentDescription = "${GameplayLocalization.ui("rename", loc)}: $name",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    label = {
                        Text(if (isHost) "$seatLabel • ${GameplayLocalization.ui("hostLabel", loc)}" else seatLabel)
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
            }
            if (onSetAi != null) {
                CompactChoice(
                    label = seatLabel,
                    options = listOf(false, true),
                    selected = isAi,
                    optionLabel = { GameplayLocalization.ui(if (it) "botLabel" else "humanLabel", loc) },
                    onSelect = onSetAi,
                    icon = if (isAi) AppIcons.SmartToy else Icons.Rounded.Person
                )
            }
        }
        below?.invoke()
    }
}

/** The lobby's one main action, kept in view while the settings above it scroll. */
@Composable
fun LobbyStartBar(
    label: String,
    enabled: Boolean,
    problems: List<String>,
    onStart: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier
                .fillMaxWidth()
                .wrapContentWidth(Alignment.CenterHorizontally)
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (problems.isNotEmpty()) {
                SelectableText {
                    Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                        problems.forEach {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            Button(
                onClick = onStart,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(label, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
