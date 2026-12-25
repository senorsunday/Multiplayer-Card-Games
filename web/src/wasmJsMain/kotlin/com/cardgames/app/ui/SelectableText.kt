package com.cardgames.app.ui

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Browser counterpart of the Android layout-only version. The page is drawn on a canvas, so the browser
 * can't select its text: this lets people drag, double-click or long-press [content] and copy it.
 */
@Composable
fun SelectableText(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val focus = remember { SelectionFocus() }
    SelectionContainer(
        modifier
            .pointerInput(focus) {
                awaitPointerEventScope {
                    while (true) {
                        when (awaitPointerEvent(PointerEventPass.Initial).type) {
                            PointerEventType.Press -> focus.pressed = true
                            PointerEventType.Exit -> focus.pressed = false
                        }
                    }
                }
            }
            .onFocusChanged { focus.focused = it.isFocused }
            .focusProperties { canFocus = focus.pressed || focus.focused },
        content
    )
}

/**
 * Selecting needs focus (Ctrl+C goes to the focused element), but plain text mustn't be a stop for the
 * Tab key, so it takes focus only from a press. Not Compose state: a change mustn't drop the focus.
 */
private class SelectionFocus {
    var pressed = false
    var focused = false
}
