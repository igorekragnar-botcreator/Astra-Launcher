/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.ui.screens.main

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.setting.AllSettings
import com.movtery.zalithlauncher.setting.enums.LauncherOrientation
import com.movtery.zalithlauncher.ui.screens.content.settings.layouts.CardPosition
import com.movtery.zalithlauncher.ui.screens.content.settings.layouts.ListSettingsCard
import com.movtery.zalithlauncher.ui.theme.StepShape
import com.movtery.zalithlauncher.ui.theme.scene.PixelScene

/** Deliberately called by MainActivity only, not by a shared activity base. */
@Composable
fun ObserveLauncherOrientation(orientation: LauncherOrientation) {
    val activity = LocalActivity.current
    LaunchedEffect(activity, orientation) {
        if (activity != null && activity.requestedOrientation != orientation.activityOrientation) {
            activity.requestedOrientation = orientation.activityOrientation
        }
    }
}

@Composable
fun LauncherOrientationSetting() {
    ListSettingsCard(
        modifier = Modifier.fillMaxWidth(),
        position = CardPosition.Middle,
        unit = AllSettings.launcherOrientation,
        items = LauncherOrientation.entries,
        title = stringResource(R.string.launcher_orientation_title),
        summary = stringResource(R.string.launcher_orientation_summary),
        getItemText = { stringResource(it.textRes) }
    )
}

/**
 * Menu workflow: choose a layout, confirm, then enter Home. No runtime I/O.
 * Uses the existing Horizon pixel landscape, stepped surfaces and typography.
 */
@Composable
fun OrientationChoiceScreen(onContinue: (LauncherOrientation) -> Unit) {
    var selection by rememberSaveable { mutableStateOf(LauncherOrientation.LANDSCAPE) }
    Box(Modifier.fillMaxSize()) {
        PixelScene(null, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.86f)))
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
            val wide = maxWidth >= 600.dp
            Column(
                Modifier.widthIn(max = 680.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(if (wide) 24.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(stringResource(R.string.launcher_orientation_welcome),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.launcher_orientation_question),
                    style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.launcher_orientation_summary),
                    style = MaterialTheme.typography.bodyMedium)
                if (wide) {
                    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LauncherOrientation.entries.forEach { value ->
                            OrientationOption(value, selection == value, { selection = value }, Modifier.weight(1f))
                        }
                    }
                } else {
                    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        LauncherOrientation.entries.forEach { value ->
                            OrientationOption(value, selection == value, { selection = value }, Modifier.fillMaxWidth())
                        }
                    }
                }
                Text(stringResource(R.string.launcher_orientation_install_hint),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { onContinue(selection) }, shape = StepShape(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.launcher_orientation_continue))
                }
            }
        }
    }
}

@Composable
private fun OrientationOption(
    orientation: LauncherOrientation,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier
) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.clip(StepShape())
        .background(if (selected) colors.primaryContainer else colors.surfaceContainerHigh)
        .selectable(selected, onClick = onClick, role = Role.RadioButton)
        .padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RadioButton(selected, onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = colors.onPrimaryContainer))
        Text(stringResource(orientation.textRes), style = MaterialTheme.typography.titleMedium,
            color = if (selected) colors.onPrimaryContainer else colors.onSurface)
    }
}
