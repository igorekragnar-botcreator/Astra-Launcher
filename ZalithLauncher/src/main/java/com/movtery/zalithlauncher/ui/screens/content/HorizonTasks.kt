/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.ui.screens.content
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.coroutine.Task
import com.movtery.zalithlauncher.coroutine.TaskSystem
import com.movtery.zalithlauncher.ui.AndroidStringText
import com.movtery.zalithlauncher.ui.theme.StepShape

@Composable
fun HorizonTaskStrip(tasks: List<Task>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val task = tasks.firstOrNull() ?: return
    val progress by task.progress.collectAsStateWithLifecycle()
    val message by task.message.collectAsStateWithLifecycle()
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 36.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClick = onOpen),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                message?.let { AndroidStringText(it, maxLines = 1) }
                    ?: Text(stringResource(R.string.horizon_tasks))
                if (progress >= 0f) Text("${(progress * 100).toInt()}%")
                if (tasks.size > 1) Text("+${tasks.size - 1}")
            }
            TextButton(onClick = { TaskSystem.cancelTask(task) }) {
                Text(stringResource(R.string.generic_cancel))
            }
        }
    }
}
