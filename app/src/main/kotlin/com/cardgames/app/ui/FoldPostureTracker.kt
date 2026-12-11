package com.cardgames.app.ui

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo

/**
 * Follows the device's fold through Jetpack WindowManager, so screens can keep content off the hinge
 * and use tabletop and book postures. Phones without a fold always report [FoldInfo.NONE].
 */
@Composable
fun rememberFoldInfo(): State<FoldInfo> {
    val activity = LocalContext.current as? Activity
    val density = LocalDensity.current
    return produceState(initialValue = FoldInfo.NONE, activity, density) {
        if (activity == null) return@produceState
        runCatching {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { info ->
                value = info.toFoldInfo(density)
            }
        }
    }
}

private fun WindowLayoutInfo.toFoldInfo(density: Density): FoldInfo {
    val fold = displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull() ?: return FoldInfo.NONE
    val vertical = fold.orientation == FoldingFeature.Orientation.VERTICAL
    val bounds = with(density) {
        FoldBounds(
            left = fold.bounds.left.toDp(),
            top = fold.bounds.top.toDp(),
            right = fold.bounds.right.toDp(),
            bottom = fold.bounds.bottom.toDp(),
            isVertical = vertical,
            separating = fold.isSeparating
        )
    }
    val posture = when {
        fold.state != FoldingFeature.State.HALF_OPENED -> FoldPosture.FLAT
        vertical -> FoldPosture.BOOK
        else -> FoldPosture.TABLETOP
    }
    return FoldInfo(posture, bounds)
}
