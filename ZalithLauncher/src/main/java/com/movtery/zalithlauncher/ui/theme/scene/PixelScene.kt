/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.ui.theme.scene

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object SceneImages {
    // Six rasters at 240x120x4 = 675 KiB of cached pixel data, independent of version count.
    // Managed/native image overhead and currently composed images are additional.
    val cache = SceneCache<SceneSpec, ImageBitmap>(6)

    fun image(spec: SceneSpec): ImageBitmap = cache.getOrPut(spec) {
        Bitmap.createBitmap(renderLandscape(spec), SCENE_WIDTH, SCENE_HEIGHT, Bitmap.Config.ARGB_8888)
            .asImageBitmap()
    }
}

/** Decorative art. Generation and cache misses never run on the main thread. */
@Composable
internal fun PixelScene(versionPath: String?, modifier: Modifier = Modifier) {
    val spec = remember(versionPath) { sceneFor(versionPath) }
    val rendered by produceState<Pair<SceneSpec, ImageBitmap>?>(null, spec) {
        value = withContext(Dispatchers.Default) { spec to SceneImages.image(spec) }
    }
    // A changed key must not briefly display the previous version's artwork.
    val image = rendered?.takeIf { it.first == spec }?.second
    if (image == null) {
        Box(modifier.background(Color(0xFF294A5B)))
    } else {
        Image(image, contentDescription = null, modifier = modifier.testTag("horizon-scene"),
            contentScale = ContentScale.Crop, filterQuality = FilterQuality.None)
    }
}
