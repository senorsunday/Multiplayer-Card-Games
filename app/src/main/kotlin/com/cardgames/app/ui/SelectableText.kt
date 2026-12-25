package com.cardgames.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Marks reading text (rules, codes, messages) that the browser version lets people select and copy;
 * :web has its own version of this file. On Android it only lays [content] out.
 *
 * Put it around text, not around buttons or anything that opens a menu or dialog; wrap controls inside
 * it in `DisableSelection`, so quick repeated clicks press them instead of selecting their label.
 */
@Composable
fun SelectableText(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier, propagateMinConstraints = true) { content() }
}
