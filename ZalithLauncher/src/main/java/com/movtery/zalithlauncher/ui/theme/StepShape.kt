/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.ui.theme

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.unit.dp

/** Two pixel steps at each corner; clamps safely for small controls. */
class StepShape(private val steps: Int = 2) : CornerBasedShape(CornerSize(8.dp), CornerSize(8.dp), CornerSize(8.dp), CornerSize(8.dp)) {
    override fun copy(topStart: CornerSize, topEnd: CornerSize, bottomEnd: CornerSize, bottomStart: CornerSize): CornerBasedShape = StepShape(steps)
    override fun createOutline(size: Size, topStart: Float, topEnd: Float, bottomEnd: Float, bottomStart: Float, layoutDirection: LayoutDirection): Outline {
        val c = (topStart / 2f).coerceAtMost(minOf(size.width, size.height) / 4f)
        val r = c * steps.coerceIn(1, 2)
        val w = size.width
        val h = size.height
        return Outline.Generic(Path().apply {
            moveTo(r, 0f); lineTo(w-r, 0f); lineTo(w-r,c); lineTo(w-c,c)
            lineTo(w-c,r); lineTo(w,r); lineTo(w,h-r); lineTo(w-c,h-r)
            lineTo(w-c,h-c); lineTo(w-r,h-c); lineTo(w-r,h); lineTo(r,h)
            lineTo(r,h-c); lineTo(c,h-c); lineTo(c,h-r); lineTo(0f,h-r)
            lineTo(0f,r); lineTo(c,r); lineTo(c,c); lineTo(r,c); close()
        })
    }
}
