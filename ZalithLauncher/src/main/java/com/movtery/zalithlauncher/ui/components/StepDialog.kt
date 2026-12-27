/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.movtery.zalithlauncher.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Blocking choices only. The content scrolls independently of the action area. */
@Composable
fun StepDialog(
    title: String,
    onDismissRequest: () -> Unit,
    actions: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest, properties = DialogProperties(dismissOnClickOutside = false)) {
        BoxWithConstraints {
            val cell = with(androidx.compose.ui.platform.LocalDensity.current) { 4.dp.toPx() }
            val shape = GenericShape { size, _ ->
                val w = size.width
                val h = size.height
                val c = cell.coerceAtMost(minOf(w, h) / 4)
                moveTo(0f, 2*c); lineTo(c, 2*c); lineTo(c, c); lineTo(2*c, c)
                lineTo(2*c, 0f); lineTo(w-2*c, 0f); lineTo(w-2*c, c); lineTo(w-c, c)
                lineTo(w-c, 2*c); lineTo(w, 2*c); lineTo(w, h-2*c); lineTo(w-c, h-2*c)
                lineTo(w-c, h-c); lineTo(w-2*c, h-c); lineTo(w-2*c, h)
                lineTo(2*c, h); lineTo(2*c, h-c); lineTo(c, h-c)
                lineTo(c, h-2*c); lineTo(0f, h-2*c); close()
            }
            Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(
                    Modifier.widthIn(max = 520.dp).heightIn(max = maxHeight).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    Column(
                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        content = content
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), content = actions)
                }
            }
        }
    }
}
