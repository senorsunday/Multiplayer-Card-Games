package com.cardgames.app.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.RangeSliderState
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlin.math.abs

/**
 * Platform-specific Balance filter range slider for Android (Material 3 1.3).
 *
 * Uses custom [startThumb] and [endThumb] with per-handle [contentDescription] semantics so screen
 * readers distinguish the four balance axes when either handle has focus, while keeping internal
 * [RangeSliderState] synchronized whenever external state (such as clearing a filter chip) changes.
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
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val startInteractionSource = remember { MutableInteractionSource() }
    val endInteractionSource = remember { MutableInteractionSource() }
    val sliderState = remember(valueRange, steps) {
        RangeSliderState(
            activeRangeStart = value.start,
            activeRangeEnd = value.endInclusive,
            steps = steps,
            valueRange = valueRange
        )
    }

    // Keep RangeSliderState synced when external actions (like removing a filter chip or Clear All) update value.
    LaunchedEffect(value.start, value.endInclusive) {
        val startDiff = abs(sliderState.activeRangeStart - value.start) > 0.001f
        val endDiff = abs(sliderState.activeRangeEnd - value.endInclusive) > 0.001f
        if (startDiff || endDiff) {
            if (value.start > sliderState.activeRangeEnd) {
                sliderState.activeRangeEnd = value.endInclusive
                sliderState.activeRangeStart = value.start
            } else {
                sliderState.activeRangeStart = value.start
                sliderState.activeRangeEnd = value.endInclusive
            }
        }
    }

    // Forward user drags from RangeSliderState back to the caller.
    LaunchedEffect(sliderState.activeRangeStart, sliderState.activeRangeEnd) {
        val start = sliderState.activeRangeStart
        val end = sliderState.activeRangeEnd
        if (abs(start - currentValue.start) > 0.001f || abs(end - currentValue.endInclusive) > 0.001f) {
            currentOnValueChange(start..end)
        }
    }

    RangeSlider(
        state = sliderState,
        modifier = modifier.semantics {
            contentDescription = axisLabel
            stateDescription = rangeText
        },
        startInteractionSource = startInteractionSource,
        endInteractionSource = endInteractionSource,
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
