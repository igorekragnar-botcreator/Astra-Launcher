/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.ui.components
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import com.movtery.zalithlauncher.ui.theme.StepShape

/** Twenty display cells do not quantize the setting: range and real steps belong to the caller. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CellSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0
) {
    val active = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else .38f)
    val inactive = MaterialTheme.colorScheme.surfaceContainerHighest
    val fraction = ((value - valueRange.start) / (valueRange.endInclusive - valueRange.start))
        .takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
    Box(modifier.heightIn(min = 48.dp).semantics(mergeDescendants = true) {}, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().height(20.dp).padding(horizontal = 8.dp)) {
            val gap = 2.dp.toPx()
            val cellWidth = ((size.width - gap * 19) / 20).coerceAtLeast(0f)
            repeat(20) { index ->
                drawRect(if ((index + .5f) / 20 <= fraction) active else inactive,
                    Offset(index * (cellWidth + gap), 0f), Size(cellWidth, size.height))
            }
        }
        val state = rememberSliderState(value = value.coerceIn(valueRange), steps = steps,
            trackRange = valueRange)
        state.value = value.coerceIn(valueRange)
        Slider(
            state = state, onValueChange = { state.value = it; onValueChange(it) }, enabled = enabled,
            onValueChangeFinished = onValueChangeFinished,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            colors = SliderDefaults.colors(activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent, disabledActiveTrackColor = Color.Transparent,
                disabledInactiveTrackColor = Color.Transparent, activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent),
            thumb = { Box(Modifier.size(8.dp, 28.dp).background(active, StepShape(steps = 1))) }
        )
    }
}
