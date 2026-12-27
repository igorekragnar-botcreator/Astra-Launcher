/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.game.renderer

import org.junit.Assert.*
import org.junit.Test

class RendererSelectionTest {
    private class Fake(val id: String, val min: String? = null, val max: String? = null): RendererInterface {
        override fun getRendererId() = id
        override fun getUniqueIdentifier() = id
        override fun getRendererName() = id
        override fun getMinMCVersion() = min
        override fun getMaxMCVersion() = max
        override fun getRendererEnv() = lazy { emptyMap<String, String>() }
        override fun getDlopenLibrary() = lazy { emptyList<String>() }
        override fun getRendererLibrary() = "fake.so"
    }
    @Test fun missingRendererFallsBackOrReturnsNullWhenDisabled() {
        val first = Fake("first")
        assertSame(first, selectRenderer(listOf(first), "removed-plugin", true))
        assertNull(selectRenderer(listOf(first), "removed-plugin", false))
        assertNull(selectRenderer(emptyList(), "removed-plugin", true))
    }
    @Test fun selectionWinsAndIncompatibleEntriesAreSkipped() {
        val old = Fake("old", max = "1.16.5")
        val future = Fake("future", min = "1.22")
        val safe = Fake("safe", min = "1.17", max = "1.21.4")
        val all = listOf(old, future, safe)
        assertSame(safe, selectRenderer(all, "old", true, "1.21.4"))
        assertSame(safe, selectRenderer(all, "safe", false, "1.17"))
        assertNull(selectRenderer(all, "old", false, "1.21"))
        assertNull(selectRenderer(listOf(old), "old", true, "1.21"))
        assertSame(old, selectRenderer(all, "old", true))
    }
    @Test fun managerClearsStaleSelectionAndHandlesEmptyRegistry() {
        // Exercise the public manager without loading real device/native renderers.
        val registryField = Renderers::class.java.getDeclaredField("renderers").apply { isAccessible = true }
        val initializedField = Renderers::class.java.getDeclaredField("isInitialized").apply { isAccessible = true }
        val currentField = Renderers::class.java.getDeclaredField("currentRenderer").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val registry = registryField.get(Renderers) as MutableList<RendererInterface>
        val oldRegistry = registry.toList()
        val oldInitialized = initializedField.getBoolean(Renderers)
        val oldCurrent = currentField.get(Renderers)
        try {
            initializedField.setBoolean(Renderers, true)
            registry.clear()
            val old = Fake("old", max = "1.16.5")
            val safe = Fake("safe")
            registry.addAll(listOf(old, safe))
            Renderers.setCurrentRenderer("old", minecraftVersion = "1.21")
            assertSame(safe, Renderers.getCurrentRenderer())
            Renderers.setCurrentRenderer("missing", retryToFirstOnFailure = false)
            assertFalse(Renderers.isCurrentRendererValid())
            registry.clear()
            Renderers.setCurrentRenderer("missing")
            assertFalse(Renderers.isCurrentRendererValid())
        } finally {
            registry.clear()
            registry.addAll(oldRegistry)
            initializedField.setBoolean(Renderers, oldInitialized)
            currentField.set(Renderers, oldCurrent)
        }
    }
}
