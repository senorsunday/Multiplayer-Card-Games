package com.cardgames.app.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.rememberRangeSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlin.math.abs

/**
 * Platform-specific Balance filter range slider for Web (Compose Multiplatform 1.13).
 *
 * Uses custom [startThumb] and [endThumb] with per-handle [contentDescription] semantics so screen
 * readers distinguish the four balance axes when either handle has focus, while keeping internal
 * slider state synchronized whenever external state (such as clearing a filter chip) changes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BalanceRangeSlider(
    value: ClosedFloatingPointRange<Float>,
    onValueChange: (ClosedFloatingPointRange<Float>) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    axisLabel: String,
    rangeText: String,
    startHandleDescription: String,
    endHandleDescription: String,
    modifier: Modifier = Modifier
) {
    val startInteractionSource = remember { MutableInteractionSource() }
    val endInteractionSource = remember { MutableInteractionSource() }
    val sliderState = rememberRangeSliderState(
        startValue = value.start,
        endValue = value.endInclusive,
        steps = steps,
        trackRange = valueRange
    )

    // Keep RangeSliderState synced when external actions (like removing a filter chip or Clear All) update value.
    LaunchedEffect(value.start, value.endInclusive) {
        val startDiff = abs(sliderState.startValue - value.start) > 0.001f
        val endDiff = abs(sliderState.endValue - value.endInclusive) > 0.001f
        if (startDiff || endDiff) {
            if (value.start > sliderState.endValue) {
                sliderState.endValue = value.endInclusive
                sliderState.startValue = value.start
            } else {
                sliderState.startValue = value.start
                sliderState.endValue = value.endInclusive
            }
        }
    }

    RangeSlider(
        state = sliderState,
        onValueChange = { next ->
            if (next.start > sliderState.endValue) {
                sliderState.endValue = next.endInclusive
                sliderState.startValue = next.start
            } else {
                sliderState.startValue = next.start
                sliderState.endValue = next.endInclusive
            }
            onValueChange(next)
        },
        modifier = modifier.semantics {
            contentDescription = axisLabel
            stateDescription = rangeText
        },
        startThumbInteractionSource = startInteractionSource,
        endThumbInteractionSource = endInteractionSource,
        startThumb = {
            SliderDefaults.Thumb(
                interactionSource = startInteractionSource,
                modifier = Modifier.semantics {
                    contentDescription = startHandleDescription
                }
            )
        },
        endThumb = {
            SliderDefaults.Thumb(
                interactionSource = endInteractionSource,
                modifier = Modifier.semantics {
                    contentDescription = endHandleDescription
                }
            )
        }
    )
}
