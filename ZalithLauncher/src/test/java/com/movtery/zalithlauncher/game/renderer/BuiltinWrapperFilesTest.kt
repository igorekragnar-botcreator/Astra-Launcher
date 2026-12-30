/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.game.renderer

import android.app.Application
import com.movtery.zalithlauncher.game.renderer.config.*
import com.movtery.zalithlauncher.game.renderer.renderers.MobileGluesRenderer
import com.movtery.zalithlauncher.path.PathManager
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class BuiltinWrapperFilesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun mobileGluesWritesAtomicallyPreservingUnmanagedKeysAndResettingManagedOnes() {
        PathManager.DIR_FILES_PRIVATE = folder.newFolder()
        val store = MemoryRendererStore()
        val renderer = MobileGluesRenderer
        val dir = File(PathManager.DIR_FILES_PRIVATE, "mobileglues").apply { mkdirs() }
        val file = File(dir, "config.json").apply { writeText("""{"userKey":42}""") }
        store.putValue("mg", "enableANGLE", ConfigScalar.IntValue(3))
        val env = renderer.getConfiguredEnv(resolveRendererConfig("mg", renderer.configSpec, globalStore = store))
        assertEquals(dir.absolutePath, env["MG_DIR_PATH"])
        assertEquals(3, JSONObject(file.readText()).getInt("enableANGLE"))
        assertEquals(42, JSONObject(file.readText()).getInt("userKey"))
        assertFalse(File(dir, "config.json.tmp").exists())
        store.removeRenderer("mg")
        renderer.getConfiguredEnv(resolveRendererConfig("mg", renderer.configSpec, globalStore = store))
        assertFalse(JSONObject(file.readText()).has("enableANGLE"))
        assertEquals(42, JSONObject(file.readText()).getInt("userKey"))
        assertFalse(File(dir, "launcher-keys").exists())
    }

    @Test fun versionStoreRoundTripsSparseTypedOverridesAndReset() {
        val version = folder.newFolder()
        val id = "builtin-test"
        val store = VersionRendererConfigStore(version, emptyMap())
        store.putValue(id, "flag", ConfigScalar.BooleanValue(false))
        store.putValue(id, "angle", ConfigScalar.IntValue(3))
        store.putEnabled(id, "angle", false)
        val loaded = VersionRendererConfigStore(version, emptyMap())
        assertEquals(ConfigScalar.BooleanValue(false), loaded.getValue(id, "flag"))
        assertEquals(ConfigScalar.IntValue(3), loaded.getValue(id, "angle"))
        assertEquals(false, loaded.getEnabled(id, "angle"))
        loaded.removeRenderer(id)
        assertTrue(VersionRendererConfigStore(version, emptyMap()).keys(id).isEmpty())
    }
}
