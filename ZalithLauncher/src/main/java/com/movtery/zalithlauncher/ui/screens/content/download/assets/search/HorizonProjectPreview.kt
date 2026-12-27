/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.ui.screens.content.download.assets.search
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.game.download.assets.platform.PlatformSearchData

@Composable
fun HorizonProjectPreview(item: PlatformSearchData?, onOpen: (PlatformSearchData) -> Unit,
    modifier: Modifier = Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.small) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (item == null) Text(stringResource(R.string.horizon_preview_hint),
                style = MaterialTheme.typography.titleLarge)
            else {
                TextButton(onClick = { onOpen(item) }) {
                    Text(item.platformTitle(), style = MaterialTheme.typography.headlineSmall)
                }
                Text(item.platformAuthor(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(item.platformDescription(), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { onOpen(item) }, shape = MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.horizon_choose_version))
                }
                Text(stringResource(R.string.horizon_dependency_hint),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
