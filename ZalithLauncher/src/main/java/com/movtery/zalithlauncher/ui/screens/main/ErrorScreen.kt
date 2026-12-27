/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0.txt>.
 */

package com.movtery.zalithlauncher.ui.screens.main

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.movtery.zalithlauncher.BuildKeys
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.ui.activities.CrashType
import com.movtery.zalithlauncher.ui.theme.scene.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Advice scrolls above a fixed action area, including at large font sizes.
 * Recovery is supplied only when CrashRecovery has a safe, not-yet-tried heap fix.
 */
@Composable
fun ErrorScreen(
    crashType: CrashType,
    shareLogs: Boolean = true,
    canUpload: Boolean = false,
    canRestart: Boolean = true,
    onShareLogsClick: () -> Unit = {},
    onUploadClick: () -> Unit = {},
    onRestartClick: () -> Unit = {},
    onExitClick: () -> Unit = {},
    onOrientationChanged: (Int) -> Unit = {},
    canRecover: Boolean = false,
    recoveryEnabled: Boolean = true,
    onRecoverClick: () -> Unit = {},
    body: @Composable ColumnScope.() -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val landscape = maxWidth > maxHeight
        // Artwork never sits beneath advice or action labels.
        if (landscape && maxWidth >= 720.dp) {
            DeadScene(Modifier.fillMaxHeight().fillMaxWidth(.28f))
        }
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 36.dp, vertical = 12.dp)
                .padding(start = if (landscape && maxWidth >= 720.dp) maxWidth * .25f else 0.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (crashType == CrashType.LAUNCHER_CRASH)
                        stringResource(R.string.crash_launcher_title, BuildKeys.LAUNCHER_NAME)
                    else stringResource(crashType.textRes),
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.error
                )
                var expanded by remember { mutableStateOf(false) }
                Box {
                    TextButton(shape = MaterialTheme.shapes.large, onClick = { expanded = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.generic_more))
                    }
                    DropdownMenu(expanded, { expanded = false }) {
                        if (canUpload) DropdownMenuItem(
                            text = { Text(stringResource(R.string.crash_link_share_button)) },
                            onClick = { expanded = false; onUploadClick() })
                        if (canRestart) DropdownMenuItem(
                            text = { Text(stringResource(R.string.crash_restart)) },
                            onClick = { expanded = false; onRestartClick() })
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.astra_crash_rotate)) },
                            onClick = {
                                expanded = false
                                onOrientationChanged(if (landscape) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                    else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
                            })
                    }
                }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = body
            )
            // Keep one filled primary action. Other actions remain available in both orientations.
            if (canRecover) {
                Button(shape = MaterialTheme.shapes.large, onClick = onRecoverClick, enabled = recoveryEnabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.crash_help_fix_restart))
                }
            } else if (shareLogs) {
                Button(shape = MaterialTheme.shapes.large, onClick = onShareLogsClick,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.crash_share_logs))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canRecover && shareLogs) TextButton(
                    shape = MaterialTheme.shapes.large,
                    onClick = onShareLogsClick, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.crash_share_logs))
                }
                TextButton(shape = MaterialTheme.shapes.large, onClick = onExitClick, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.crash_exit))
                }
            }
        }
    }
}

/** The same original landscape, remapped to an intentionally quiet, dead palette. */
@Composable
private fun DeadScene(modifier: Modifier) {
    val image by produceState<ImageBitmap?>(null) {
        value = withContext(Dispatchers.Default) {
            val source = ScenePalette.NIGHT
            val oldColors = source.sky.toList() +
                listOf(source.disc, source.far, source.middle, source.near, source.trees)
            val newColors = listOf(0xFF25272D, 0xFF38383E, 0xFF515058, 0xFF777078,
                0xFFB9A6A0, 0xFF655A60, 0xFF4A4149, 0xFF342E36, 0xFF211F26).map { it.toInt() }
            val mapping = oldColors.zip(newColors).toMap()
            val pixels = renderLandscape(SceneSpec(1482, source))
            pixels.indices.forEach { i -> pixels[i] = mapping[pixels[i]] ?: pixels[i] }
            Bitmap.createBitmap(pixels, SCENE_WIDTH, SCENE_HEIGHT, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }
    image?.let {
        Image(it, null, modifier, contentScale = ContentScale.Crop, filterQuality = FilterQuality.None)
    }
}
