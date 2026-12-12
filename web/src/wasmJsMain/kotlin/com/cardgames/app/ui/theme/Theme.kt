package com.cardgames.app.ui.theme

import androidx.compose.ui.composed
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.focus.getFocusedRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.text.font.FontFamily
import com.cardgames.app.ui.KeyboardInputMode
import com.cardgames.app.ui.drawFocusRing
import com.cardgames.app.ui.trackKeyboardInputMode
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.cardgames.app.data.AppThemeMode
import com.cardgames.app.data.CardBackPattern
import com.cardgames.app.data.TableFeltTheme

/**
 * Browser counterpart of the Android `Theme.kt`: the same tokens (ThemeTokens.kt is shared), with
 * the bundled OFL fonts loaded from the site at start-up instead of Android resources.
 */
object WebFonts {
    var display: FontFamily = FontFamily.Serif
    var body: FontFamily = FontFamily.SansSerif
}

val DisplayFontFamily: FontFamily get() = WebFonts.display

val BodyFontFamily: FontFamily get() = WebFonts.body

@Composable
fun CardGamesTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    highContrast: Boolean = false,
    reduceMotion: Boolean = false,
    feltTheme: TableFeltTheme = TableFeltTheme.EMERALD_FELT,
    cardBackPattern: CardBackPattern = CardBackPattern.CLASSIC_LATTICE,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    CompositionLocalProvider(
        LocalReduceMotion provides (reduceMotion || prefersReducedMotion()),
        LocalHighContrast provides highContrast,
        LocalTableFeltTheme provides feltTheme,
        LocalCardBackPattern provides cardBackPattern
    ) {
        MaterialTheme(
            colorScheme = feltColorScheme(feltTheme, useDark, highContrast),
            typography = CardGamesTypography,
            shapes = CardGamesShapes,
            content = { KeyboardFocusRingHost(content) }
        )
    }
}

/**
 * Draws the keyboard focus ring ([drawFocusRing]) around whichever control below it has focus, while
 * the user drives the page with the keyboard or a switch.
 */
@Composable
private fun KeyboardFocusRingHost(content: @Composable () -> Unit) {
    Box(Modifier.keyboardFocusRing()) { content() }
}

/**
 * Draws the keyboard focus ring ([drawFocusRing]) around whichever control inside this element has
 * focus. The theme puts one on the whole page; a dialog's content carries its own, as on Android.
 */
fun Modifier.keyboardFocusRing(): Modifier = composed {
    val mode = remember { KeyboardInputMode() }
    val outer = MaterialTheme.colorScheme.tertiary
    val inner = MaterialTheme.colorScheme.background
    this
        .trackKeyboardInputMode(mode)
        .then(FocusRingElement(mode, outer, inner))
}

private data class FocusRingElement(val mode: KeyboardInputMode, val outer: Color, val inner: Color) :
    ModifierNodeElement<FocusRingNode>() {
    override fun create() = FocusRingNode(mode, outer, inner)
    override fun update(node: FocusRingNode) {
        node.mode = mode
        node.outer = outer
        node.inner = inner
        node.invalidateDraw()
    }
}

/**
 * Observes focus below it through a never-focusable focus target, and redraws for a short while after
 * each key press so the ring follows focus moves and the scroll that brings the new control into view.
 */
private class FocusRingNode(var mode: KeyboardInputMode, var outer: Color, var inner: Color) :
    DelegatingNode(), DrawModifierNode, KeyInputModifierNode {
    private val target = delegate(FocusTargetModifierNode(Focusability.Never) { _, _ -> followFocus() })
    private var follow: Job? = null

    private fun followFocus() {
        if (!isAttached) return
        if (target.getFocusedRect() != null) mode.onFocusMoved()
        follow?.cancel()
        follow = coroutineScope.launch {
            val until = TimeSource.Monotonic.markNow() + 600.milliseconds
            while (until.hasNotPassedNow()) {
                withFrameNanos { }
                invalidateDraw()
            }
        }
    }

    override fun onPreKeyEvent(event: KeyEvent): Boolean {
        followFocus()
        return false
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = false

    override fun ContentDrawScope.draw() {
        drawContent()
        if (!mode.active) return
        val bounds = target.getFocusedRect() ?: return
        drawFocusRing(bounds, outer, inner)
    }
}

@JsFun("() => !!(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches)")
private external fun prefersReducedMotion(): Boolean
