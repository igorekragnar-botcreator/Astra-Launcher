/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.game.renderer

import com.movtery.zalithlauncher.game.version.installed.utils.isBiggerVer
import com.movtery.zalithlauncher.game.version.installed.utils.isLowerVer

/** No indexing into a potentially empty plugin registry; never choose an incompatible fallback. */
internal fun selectRenderer(
    renderers: List<RendererInterface>,
    identifier: String,
    allowFallback: Boolean,
    minecraftVersion: String? = null
): RendererInterface? {
    fun compatible(renderer: RendererInterface): Boolean = minecraftVersion == null ||
        ((renderer.getMinMCVersion()?.let { !minecraftVersion.isLowerVer(it) } ?: true) &&
            (renderer.getMaxMCVersion()?.let { !minecraftVersion.isBiggerVer(it) } ?: true))
    return renderers.firstOrNull { it.getUniqueIdentifier() == identifier && compatible(it) }
        ?: if (allowFallback) renderers.firstOrNull(::compatible) else null
}
