package com.cardgames.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard

/**
 * Makes Copy and Cut in Compose's own menus work on a page served over plain HTTP, as an Android host's
 * Wi-Fi page is. Browsers keep the Clipboard API from such pages, and Compose's clipboard then does
 * nothing. Pasting there still needs the keyboard, since no page may read the clipboard over HTTP.
 */
@Composable
fun PlainHttpClipboard(content: @Composable () -> Unit) {
    val base = LocalClipboard.current
    CompositionLocalProvider(LocalClipboard provides remember(base) { CopyCommandClipboard(base) }, content = content)
}

private class CopyCommandClipboard(base: Clipboard) : Clipboard by base {
    @OptIn(InternalComposeUiApi::class)
    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        clipEntry?.fallbackPlainText?.let { Browser.copyToClipboard(it) }
    }
}
