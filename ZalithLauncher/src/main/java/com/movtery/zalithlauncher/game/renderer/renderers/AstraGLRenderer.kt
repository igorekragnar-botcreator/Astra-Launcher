/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.movtery.zalithlauncher.game.renderer.renderers

import com.movtery.zalithlauncher.game.renderer.RendererInterface

/**
 * AstraGL: the launcher's own Mesa build (Mesa 23.1 + Zink behind the OSMesa interface,
 * Vulkan underneath). The library is bundled in jniLibs as [LIBRARY_NAME] and loaded through
 * the native OSMesa bridge.
 *
 * The renderer id is the upstream "vulkan_zink" one on purpose: the native `pojavInitOpenGL`
 * maps it to `RENDERER_VK_ZINK`, loads Vulkan, sets `GALLIUM_DRIVER=zink` and installs the
 * OSMesa bridge table, which is exactly the path this library is built for. The Kotlin side
 * then adds the Zink environment overrides on top, like for every other Mesa renderer.
 */
object AstraGLRenderer : RendererInterface {
    /** File name of the bundled library inside the app's native library directory. */
    const val LIBRARY_NAME = "libOSMesa_astragl.so"

    override fun getRendererId(): String = "vulkan_zink"
    override fun getUniqueIdentifier(): String = "6f1c3e2a-8d4b-4c7e-9a1f-3b5d7e9c2a41"
    override fun getRendererName(): String = "AstraGL"
    override fun getMaxMCVersion(): String = "26.3-snapshot-3"
    override fun getDisplayMaxMCVersion(): String = "26.2"
    override fun getRendererEnv(): Lazy<Map<String, String>> = lazy {
        mapOf(
            "LIBGL_ES" to "3",
            // Tells the native OSMesa bridge to hand the real ANativeWindow to Mesa, so zink's
            // kopper backend can present the frame itself instead of going through a CPU buffer.
            "ASTRA_GL_WINDOW_TARGET" to "1"
        )
    }
    override fun getDlopenLibrary(): Lazy<List<String>> = lazy { emptyList() }
    override fun getRendererLibrary(): String = LIBRARY_NAME
}
