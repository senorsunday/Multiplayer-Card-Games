package com.cardgames.app.ui

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min

// Platform-free window model shared by the Android app and the web build (:web compiles this file).
// Each platform reports its fold, if any; every screen reads the same size classes from here.

/** Material 3 window width classes (m3.material.io, "Applying layout"), compact to extra-large. */
enum class WidthClass { COMPACT, MEDIUM, EXPANDED, LARGE, EXTRA_LARGE }

/** Material 3 window height classes. A short window is usually a phone in landscape. */
enum class HeightClass { COMPACT, MEDIUM, EXPANDED }

/**
 * How a foldable is held. [BOOK]: half open with a vertical hinge, read like a book. [TABLETOP]: half
 * open with a horizontal hinge, the lower half resting on a table. [FLAT]: no fold, or fully open.
 */
enum class FoldPosture { FLAT, BOOK, TABLETOP }

/**
 * A hinge or seam that content shouldn't straddle, in dp from the top-left of the app's window.
 * [separating] is true when the two sides are physically apart (a hinge with a gap, or a half-open fold).
 */
@Immutable
data class FoldBounds(val left: Dp, val top: Dp, val right: Dp, val bottom: Dp, val isVertical: Boolean, val separating: Boolean)

/** What a platform knows about its fold before layout; [WindowLayout] adds the measured size. */
@Immutable
data class FoldInfo(val posture: FoldPosture = FoldPosture.FLAT, val bounds: FoldBounds? = null) {
    companion object {
        val NONE = FoldInfo()
    }
}

@Immutable
data class WindowLayout(
    val width: Dp,
    val height: Dp,
    val fold: FoldInfo = FoldInfo.NONE
) {
    val widthClass: WidthClass = when {
        width < 600.dp -> WidthClass.COMPACT
        width < 840.dp -> WidthClass.MEDIUM
        width < 1200.dp -> WidthClass.EXPANDED
        width < 1600.dp -> WidthClass.LARGE
        else -> WidthClass.EXTRA_LARGE
    }

    val heightClass: HeightClass = when {
        height < 480.dp -> HeightClass.COMPACT
        height < 900.dp -> HeightClass.MEDIUM
        else -> HeightClass.EXPANDED
    }

    /** Side navigation instead of a bottom bar: from medium width, or on a short landscape phone. */
    val useNavigationRail: Boolean
        get() = widthClass >= WidthClass.MEDIUM || (heightClass == HeightClass.COMPACT && width >= 480.dp)

    /** Two panes side by side (list and detail, or two home columns). */
    val useTwoPanes: Boolean
        get() = widthClass >= WidthClass.EXPANDED || fold.posture == FoldPosture.BOOK

    /** A vertical hinge to keep content off, when the device is folded like a book. */
    val bookHinge: FoldBounds?
        get() = fold.bounds?.takeIf { it.isVertical && (fold.posture == FoldPosture.BOOK || it.separating) }

    /** A horizontal hinge to keep content off, when the device stands like a laptop. */
    val tabletopHinge: FoldBounds?
        get() = fold.bounds?.takeIf { !it.isVertical && (fold.posture == FoldPosture.TABLETOP || it.separating) }

    /**
     * Playing-card size for the table, as large as the window comfortably allows so cards stay legible
     * on tablets and desktops (and on high-density phones held in landscape, smaller to keep the hand visible).
     */
    val tableCardSize: DpSize
        get() {
            val usableHeight = tabletopHinge?.let { height - it.bottom } ?: height
            val byWidth = when (widthClass) {
                WidthClass.COMPACT -> 80.dp
                WidthClass.MEDIUM -> 92.dp
                WidthClass.EXPANDED -> 104.dp
                WidthClass.LARGE -> 116.dp
                WidthClass.EXTRA_LARGE -> 128.dp
            }
            // A card may take up to about a sixth of the usable height (a fifth of the half below a tabletop hinge).
            val byHeight = if (tabletopHinge != null) usableHeight / 2.2f else usableHeight / 6.2f
            val w = min(byWidth, byHeight / CARD_ASPECT).coerceAtLeast(60.dp)
            return DpSize(w, w * CARD_ASPECT)
        }

    /** Widest a reading column should grow before text lines get too long to follow (WCAG 1.4.8). */
    val readableContentWidth: Dp
        get() = when (widthClass) {
            WidthClass.COMPACT, WidthClass.MEDIUM -> width
            WidthClass.EXPANDED -> 1040.dp
            WidthClass.LARGE -> 1320.dp
            WidthClass.EXTRA_LARGE -> 1560.dp
        }

    companion object {
        const val CARD_ASPECT = 1.425f
    }
}

val LocalWindowLayout = compositionLocalOf { WindowLayout(width = 400.dp, height = 800.dp) }

/** Card size used by [ProceduralCardView] when a screen doesn't pass one. The table sets it from [WindowLayout]. */
val LocalCardSize = compositionLocalOf { DpSize(80.dp, 114.dp) }

/** Measures the space it is given and provides [LocalWindowLayout] for everything inside. */
@Composable
fun ProvideWindowLayout(fold: FoldInfo = FoldInfo.NONE, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layout = remember(maxWidth, maxHeight, fold) { WindowLayout(maxWidth, maxHeight, fold) }
        CompositionLocalProvider(LocalWindowLayout provides layout) {
            content()
        }
    }
}

/**
 * Two panes side by side, centred and capped at [WindowLayout.readableContentWidth]. On a foldable held
 * like a book, the split lands on the hinge so neither pane is folded through the middle.
 */
/** The narrowest first pane worth splitting on the hinge for. */
private val MIN_HINGE_PANE_WIDTH = 160.dp

@Composable
fun TwoPaneRow(
    modifier: Modifier = Modifier,
    gutter: Dp = 20.dp,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit
) {
    val layout = LocalWindowLayout.current
    val hinge = layout.bookHinge
    var originX by remember { mutableStateOf(0.dp) }
    var rowWidth by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    // In a right-to-left language the first pane sits on the right, so it ends at the hinge's right edge.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier
                .fillMaxHeight()
                .widthIn(max = layout.readableContentWidth)
                .fillMaxWidth()
                .onGloballyPositioned {
                    with(density) {
                        originX = it.positionInWindow().x.toDp()
                        rowWidth = it.size.width.toDp()
                    }
                }
        ) {
            val rowRight = originX + rowWidth
            val firstWidth = when {
                hinge == null || rowWidth <= 0.dp -> null
                !rtl && hinge.left > originX -> hinge.left - originX - gutter / 2
                rtl && hinge.right < rowRight -> rowRight - hinge.right - gutter / 2
                else -> null
            }
            if (firstWidth != null && hinge != null && firstWidth >= MIN_HINGE_PANE_WIDTH) {
                // The first pane ends at the hinge; the second starts after it.
                first(Modifier.width(firstWidth).fillMaxHeight())
                Spacer(Modifier.width((hinge.right - hinge.left) + gutter))
                second(Modifier.weight(1f).fillMaxHeight())
            } else if (firstWidth != null && hinge != null) {
                // Too little room before the hinge for a pane: leave that strip and the hinge empty and
                // put both panes beyond it, so neither is folded.
                val beforeAndHinge = if (rtl) rowRight - hinge.left else hinge.right - originX
                Spacer(Modifier.width((beforeAndHinge + gutter / 2).coerceAtLeast(0.dp)))
                first(Modifier.weight(1f).fillMaxHeight())
                Spacer(Modifier.width(gutter))
                second(Modifier.weight(1f).fillMaxHeight())
            } else {
                first(Modifier.weight(1f).fillMaxHeight())
                Spacer(Modifier.width(gutter))
                second(Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}
