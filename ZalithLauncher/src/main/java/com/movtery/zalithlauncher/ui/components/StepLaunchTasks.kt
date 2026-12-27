/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.movtery.zalithlauncher.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.movtery.zalithlauncher.ui.AndroidStringText
import com.movtery.zalithlauncher.coroutine.TitledTask
import com.movtery.zalithlauncher.coroutine.TaskStage

/** Uses the real launch task state; an unknown progress is never presented as a percentage. */
@Composable
fun StepLaunchTasks(tasks: List<TitledTask>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tasks.forEach { entry ->
            val stage by entry.task.stage.collectAsStateWithLifecycle()
            val progress by entry.task.progress.collectAsStateWithLifecycle()
            val message by entry.task.message.collectAsStateWithLifecycle()
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (stage == TaskStage.COMPLETED) "✓" else "◇")
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AndroidStringText(text = entry.title, style = MaterialTheme.typography.bodyLarge)
                    if (stage == TaskStage.RUNNING) {
                        message?.let { AndroidStringText(text = it, style = MaterialTheme.typography.bodySmall) }
                        if (progress < 0) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else {
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                            Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
