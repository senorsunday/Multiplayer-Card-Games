package com.cardgames.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.GameplayLocalization

// The form controls every setup and settings screen is built from, shared with the web build (:web
// compiles this file). One kind of input per kind of question: on/off is an AccessibleSwitchRow, one
// of a few is a ChoiceField, a small number is a NumberStepper, and buttons are left for actions.

/**
 * True when explanations are always written out under their setting. Otherwise each one waits behind an
 * info button beside its label. Set by "Always show descriptions" and by "Maximum accessibility".
 */
val LocalShowDescriptions = compositionLocalOf { false }

/** On where the settings are someone else's to change, as in a lobby you joined: they can be read, not changed. */
val LocalSettingsLocked = compositionLocalOf { false }

/** An info button that shows or hides one setting's explanation. A tap, a key press or a switch all work. */
@Composable
private fun HintButton(label: String, open: Boolean, onToggle: () -> Unit) {
    val loc = LocalAppLocale.current.code
    val name = GameplayLocalization.ui("hintForFormat", loc, label)
    val state = GameplayLocalization.balance(if (open) "hideDetails" else "showDetails", loc)
    IconButton(
        onClick = onToggle,
        modifier = Modifier.size(48.dp).semantics { stateDescription = state }
    ) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = name,
            tint = if (open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

/** A label whose [description] is a hint: hidden behind an info button unless descriptions are always shown. */
@Composable
fun HintLabel(
    label: String,
    description: String?,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    fontWeight: FontWeight = FontWeight.Medium,
    isHeading: Boolean = false,
    icon: ImageVector? = null
) {
    val alwaysShown = LocalShowDescriptions.current
    val hint = description?.takeIf { it.isNotBlank() }
    var open by rememberSaveable(label) { mutableStateOf(false) }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = label,
                style = style,
                fontWeight = fontWeight,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .then(if (isHeading) Modifier.semantics { heading() } else Modifier)
            )
            if (hint != null && !alwaysShown) HintButton(label, open) { open = !open }
        }
        if (hint != null && (alwaysShown || open)) {
            SelectableText {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = 2.dp, bottom = 4.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
        }
    }
}

/**
 * One choice out of [options]. Up to three short options sit side by side as a segmented control;
 * more, or longer ones, or large text, fold into a menu, so nothing scrolls sideways out of sight.
 * Turn [showLabel] off when the group's title already says it; screen readers still hear [label].
 */
@Composable
fun <T> ChoiceField(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    optionDescription: ((T) -> String?)? = null,
    optionGroup: ((T) -> String)? = null,
    enabled: Boolean = true,
    showLabel: Boolean = true
) {
    val changeable = enabled && !LocalSettingsLocked.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val sideBySide = showLabel && maxWidth >= widthForTextScale(520.dp, maxGrowth = 2f)
        val controlWidth = if (sideBySide) (maxWidth - 16.dp) / 2 else maxWidth
        val segmented = optionGroup == null && options.size in 2..3 && segmentsFit(options.map(optionLabel), controlWidth)
        val control: @Composable (Modifier) -> Unit = { m ->
            if (segmented) {
                SegmentedChoice(label, options, selected, optionLabel, onSelect, changeable, m)
            } else {
                MenuChoice(label, options, selected, optionLabel, onSelect, optionDescription, optionGroup, changeable, m)
            }
        }
        if (!showLabel) {
            control(Modifier.fillMaxWidth())
        } else if (sideBySide) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HintLabel(label, description, Modifier.weight(1f))
                control(Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(if (description == null) 6.dp else 0.dp)) {
                HintLabel(label, description)
                control(Modifier.fillMaxWidth())
            }
        }
    }
}

/** Whether every label fits on one line in an equal share of [width], with room for the check mark. */
@Composable
private fun segmentsFit(labels: List<String>, width: Dp): Boolean {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    val widest = remember(labels, style, density) {
        labels.maxOf { measurer.measure(it, style, maxLines = 1).size.width }
    }
    return with(density) { widest.toDp() } + 50.dp <= width / labels.size
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> SegmentedChoice(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    enabled: Boolean,
    modifier: Modifier
) {
    SingleChoiceSegmentedButtonRow(modifier.semantics { contentDescription = label }) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                modifier = Modifier.heightIn(min = 48.dp).spokenAsOption(option == selected)
            ) {
                Text(optionLabel(option), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun <T> MenuChoice(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    optionDescription: ((T) -> String?)?,
    optionGroup: ((T) -> String)?,
    enabled: Boolean,
    modifier: Modifier
) {
    var open by remember { mutableStateOf(false) }
    val current = optionLabel(selected)
    BoxWithConstraints(modifier) {
        val fieldWidth = maxWidth
        Surface(
            onClick = { open = true },
            enabled = enabled,
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth().semantics {
                role = Role.DropdownList
                // Not a stateDescription, which browsers leave out.
                contentDescription = "$label: $current"
            }
        ) {
            Row(
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = current,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (enabled) Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
            }
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.widthIn(min = fieldWidth).heightIn(max = 440.dp)
        ) {
            var lastGroup: String? = null
            options.forEach { option ->
                val group = optionGroup?.invoke(option)
                if (group != null && group != lastGroup) {
                    Text(
                        text = group,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).semantics { heading() }
                    )
                    lastGroup = group
                }
                val isSelected = option == selected
                val detail = optionDescription?.invoke(option)?.takeIf { it.isNotBlank() }
                DropdownMenuItem(
                    text = {
                        Column(Modifier.padding(vertical = if (detail == null) 0.dp else 6.dp)) {
                            Text(optionLabel(option))
                            if (detail != null) {
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    trailingIcon = if (isSelected) {
                        { Icon(Icons.Rounded.Check, contentDescription = null) }
                    } else null,
                    onClick = {
                        open = false
                        onSelect(option)
                    },
                    modifier = Modifier.spokenAsOption(isSelected)
                )
            }
        }
    }
}

/** A one-word choice that shares a row with something else: the current value with a menu behind it. */
@Composable
fun <T> CompactChoice(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    showLabel: Boolean = false
) {
    var open by remember { mutableStateOf(false) }
    val current = optionLabel(selected)
    Box(modifier) {
        TextButton(
            onClick = { open = true },
            contentPadding = PaddingValues(start = 10.dp, end = 4.dp),
            modifier = Modifier.defaultMinSize(minHeight = 48.dp).semantics {
                role = Role.DropdownList
                // Not a stateDescription, which browsers leave out.
                contentDescription = "$label: $current"
            }
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(if (showLabel) "$label: $current" else current, maxLines = 1)
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                val isSelected = option == selected
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    trailingIcon = if (isSelected) {
                        { Icon(Icons.Rounded.Check, contentDescription = null) }
                    } else null,
                    onClick = {
                        open = false
                        onSelect(option)
                    },
                    modifier = Modifier.spokenAsOption(isSelected)
                )
            }
        }
    }
}

/** One entry of an [OverflowMenu]. */
class MenuAction(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/** The less-used actions of a screen or card, behind one "More options" button. */
@Composable
fun OverflowMenu(actions: List<MenuAction>, modifier: Modifier = Modifier) {
    val loc = LocalAppLocale.current.code
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.MoreVert, contentDescription = GameplayLocalization.ui("moreOptions", loc))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    leadingIcon = { Icon(action.icon, contentDescription = null) },
                    onClick = {
                        open = false
                        action.onClick()
                    }
                )
            }
        }
    }
}

/** A small whole number with one button either side, such as how many seats a table has. */
@Composable
fun NumberStepper(
    label: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
    decreaseLabel: String,
    increaseLabel: String,
    modifier: Modifier = Modifier,
    description: String? = null
) {
    // A second quick press can come before the first one's value is drawn, and still counts from there.
    var latest by remember(value) { mutableStateOf(value) }
    fun step(by: Int) {
        val next = latest + by
        if (next !in range) return
        latest = next
        onChange(next)
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        HintLabel(label, description, Modifier.weight(1f))
        FilledTonalIconButton(
            onClick = { step(-1) },
            enabled = value > range.first,
            modifier = Modifier.size(48.dp)
        ) { Icon(AppIcons.Remove, contentDescription = decreaseLabel) }
        Text(
            text = "$value",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .widthIn(min = 40.dp)
                .semantics {
                    contentDescription = "$label: $value"
                    liveRegion = LiveRegionMode.Polite
                }
        )
        FilledTonalIconButton(
            onClick = { step(1) },
            enabled = value < range.last,
            modifier = Modifier.size(48.dp)
        ) { Icon(Icons.Rounded.Add, contentDescription = increaseLabel) }
    }
}

/** A titled card holding related settings. Every group on every screen looks the same. */
@Composable
fun SettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    description: String? = null,
    emphasized: Boolean = false,
    /** On when the settings here are someone else's to change. */
    locked: Boolean = false,
    content: @Composable () -> Unit
) {
    GroupSurface(modifier, emphasized, locked) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HintLabel(
                label = title,
                description = description,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                isHeading = true,
                icon = icon
            )
            content()
        }
    }
}

/**
 * A [SettingsGroup] that starts folded to one row, for settings most tables never touch. [summary]
 * says what's inside while it's folded, such as how many rules were changed.
 */
@Composable
fun ExpandableSettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    summary: String? = null,
    description: String? = null,
    emphasized: Boolean = false,
    initiallyExpanded: Boolean = false,
    /** On when the settings here are someone else's to change. */
    locked: Boolean = false,
    content: @Composable () -> Unit
) {
    val loc = LocalAppLocale.current.code
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    val state = GameplayLocalization.balance(if (expanded) "hideDetails" else "showDetails", loc)
    GroupSurface(modifier, emphasized, locked) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClickLabel = state) { expanded = !expanded }
                    .defaultMinSize(minHeight = 56.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .semantics(mergeDescendants = true) {
                        heading()
                        stateDescription = state
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (summary != null) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) AppIcons.ExpandLess else AppIcons.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (expanded) {
                Column(
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (description != null && LocalShowDescriptions.current) {
                        SelectableText {
                            Text(
                                text = description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    content()
                }
            }
        }
    }
}

@Composable
private fun GroupSurface(modifier: Modifier, emphasized: Boolean, locked: Boolean, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = cardBorderStroke(emphasized = emphasized)
    ) { CompositionLocalProvider(LocalSettingsLocked provides locked, content = content) }
}
