package com.cardgames.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.time.TimeSource

/**
 * Accessible section heading marked with `heading()` semantics for TalkBack / Switch Access
 * landmark navigation (WCAG 1.3.1 & 2.4.6).
 */
@Composable
fun SectionHeading(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.semantics { heading() }
    )
}

/**
 * What screen readers say for a picture or icon inside something tappable. It counts as text, not as a
 * content description: in a browser, one description replaces all the text it is tapped with, which left
 * games in a list without their names.
 */
fun Modifier.spokenAsText(words: String): Modifier = clearAndSetSemantics { text = AnnotatedString(words) }

/**
 * Has screen readers say whether this is the [chosen] one of a few options. Android goes by `selected`.
 * Browsers ignore that here: they want a radio button, and take whether it is on from its toggle state.
 */
fun Modifier.spokenAsOption(chosen: Boolean): Modifier = semantics {
    role = Role.RadioButton
    selected = chosen
    toggleableState = ToggleableState(chosen)
}

/** Has screen readers say whether something is [on], when a tap turns it on or off. See [spokenAsOption]. */
fun Modifier.spokenAsToggle(on: Boolean): Modifier = semantics {
    role = Role.Checkbox
    selected = on
    toggleableState = ToggleableState(on)
}

/**
 * Full-row accessible Switch control: merges label and switch state into a single >= 56dp touch target
 * with `Role.Switch` semantics (WCAG 2.5.8 & Android a11y). [subtitle] explains the setting and is a
 * hint (see [HintLabel]); [status] says what is happening now, so it always shows.
 */
@Composable
fun AccessibleSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    status: String? = null
) {
    val changeable = !LocalSettingsLocked.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .toggleable(
                value = checked,
                enabled = changeable,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            HintLabel(label = title, description = subtitle)
            if (status != null) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = changeable
        )
    }
}

/**
 * Widens a fixed-width card in step with the user's text size, so titles stay readable at large font
 * scales instead of being cut to a few letters (WCAG 1.4.4 Resize Text). Capped so a carousel still
 * shows more than one card.
 */
@Composable
fun widthForTextScale(base: Dp, maxGrowth: Float = 1.6f): Dp =
    base * LocalDensity.current.fontScale.coerceIn(1f, maxGrowth)

/**
 * Whether the user is driving the app from a keyboard, D-pad or switch right now. A key press turns it
 * on; a press with a mouse, finger or stylus turns it off, so tapping a button doesn't leave a ring.
 */
class KeyboardInputMode {
    var active by mutableStateOf(false)
    private var lastPointerPress: TimeSource.Monotonic.ValueTimeMark? = null

    fun onKey() {
        active = true
    }

    fun onPointerPress() {
        active = false
        lastPointerPress = TimeSource.Monotonic.markNow()
    }

    /** Focus that arrives without a recent press came from the keyboard (the first Tab reaches no key handler). */
    fun onFocusMoved() {
        val press = lastPointerPress
        if (press == null || press.elapsedNow().inWholeMilliseconds > 400) active = true
    }
}

/** Feeds key and pointer presses anywhere below this modifier into [mode]. */
fun Modifier.trackKeyboardInputMode(mode: KeyboardInputMode): Modifier = this
    .pointerInput(mode) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press) mode.onPointerPress()
            }
        }
    }
    .onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown) mode.onKey()
        false
    }

/**
 * Draws a clear two-tone ring around [bounds], the control with keyboard focus, for keyboard, D-pad and
 * switch users (WCAG 2.4.7 Focus Visible and 2.4.13 Focus Appearance). Material's own focus state is a
 * faint tint that is easy to lose on the felt colours, so each platform's theme draws this one ring for
 * every focusable control instead of each screen styling its own. A thin halo in [inner] keeps the
 * [outer] ring at 3:1 or more against whatever fill sits under it.
 */
fun DrawScope.drawFocusRing(bounds: Rect, outer: Color, inner: Color) {
    if (bounds.width <= 0f || bounds.height <= 0f) return
    val gap = 2.dp.toPx()
    val ring = 3.dp.toPx()
    val radius = CornerRadius(12.dp.toPx())
    drawRoundRect(
        color = inner,
        topLeft = Offset(bounds.left - gap / 2, bounds.top - gap / 2),
        size = Size(bounds.width + gap, bounds.height + gap),
        cornerRadius = radius,
        style = Stroke(width = gap)
    )
    drawRoundRect(
        color = outer,
        topLeft = Offset(bounds.left - gap - ring / 2, bounds.top - gap - ring / 2),
        size = Size(bounds.width + 2 * gap + ring, bounds.height + 2 * gap + ring),
        cornerRadius = radius,
        style = Stroke(width = ring)
    )
}
