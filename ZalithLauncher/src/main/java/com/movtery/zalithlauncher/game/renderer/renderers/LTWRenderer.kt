/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.game.renderer.renderers

import com.movtery.zalithlauncher.game.renderer.RendererInterface

/** Optional core-profile wrapper; the existing SDL/input bridge is unchanged. */
object LTWRenderer : RendererInterface {
    override fun getRendererId() = "opengles3_ltw"
    override fun getUniqueIdentifier() = "9d216e94-6404-43d3-82fa-849a428f1e79"
    override fun getRendererName() = "LTW (experimental)"
    override fun getMinMCVersion() = "1.17"
    override fun getMaxMCVersion() = "26.2"
    override fun getRendererEnv() = lazy {
        mapOf("LIBGL_ES" to "3", "LIBGL_EGL" to "libEGL.so")
    }
    override fun getDlopenLibrary() = lazy { emptyList<String>() }
    override fun getRendererLibrary() = "libltw.so"
    override fun getRendererEGL() = "libltw.so"
    override fun usesMesaEnvironment() = false
}
