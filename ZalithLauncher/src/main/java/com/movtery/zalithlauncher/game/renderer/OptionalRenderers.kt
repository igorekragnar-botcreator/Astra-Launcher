/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.game.renderer

import com.movtery.zalithlauncher.game.renderer.renderers.AstraGLRenderer
import com.movtery.zalithlauncher.game.renderer.renderers.LTWRenderer
import java.io.File

/** Keep the same order and omit native renderers absent from an ABI's package. */
internal fun availableOptionalRenderers(nativeLibraryDir: File): List<RendererInterface> =
    listOf(AstraGLRenderer, LTWRenderer).filter {
        File(nativeLibraryDir, it.getRendererLibrary()).isFile
    }
