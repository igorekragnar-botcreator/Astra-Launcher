/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.game.renderer

import com.movtery.zalithlauncher.game.renderer.config.*
import com.movtery.zalithlauncher.game.renderer.renderers.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

internal class MemoryRendererStore : RendererConfigStore {
    private val values = mutableMapOf<Pair<String, String>, ConfigScalar>()
    private val flags = mutableMapOf<Pair<String, String>, Boolean>()
    override fun getValue(rendererId: String, entryId: String) = values[rendererId to entryId]
    override fun putValue(rendererId: String, entryId: String, value: ConfigScalar) { values[rendererId to entryId] = value }
    override fun getEnabled(rendererId: String, entryId: String) = flags[rendererId to entryId]
    override fun putEnabled(rendererId: String, entryId: String, enabled: Boolean) { flags[rendererId to entryId] = enabled }
    override fun removeEntry(rendererId: String, entryId: String) { values.remove(rendererId to entryId); flags.remove(rendererId to entryId) }
    override fun removeRenderer(rendererId: String) { keys(rendererId).forEach { removeEntry(rendererId, it) } }
    override fun keys(rendererId: String) = (values.keys + flags.keys).filter { it.first == rendererId }.map { it.second }.toSet()
}

class BuiltinWrappersTest {
    @Test fun newVersionsHaveBundledFallbackWithoutFalsifyingOlderRendererCaps() {
        val renderers = listOf(NGGL4ESRenderer, GL4ESRenderer, MobileGluesRenderer, SimpleFPEWrapperRenderer, KopperZinkRenderer, LTWRenderer)
        for (version in listOf("1.21.5", "1.21.11", "26.2", "26.3-snapshot-4", "26.3", "26.4", "27.1")) {
            for (renderer in listOf(MobileGluesRenderer, SimpleFPEWrapperRenderer)) {
                assertSame(version, renderer, selectRenderer(renderers, renderer.getUniqueIdentifier(), false, version))
            }
            assertNotNull(version, selectRenderer(renderers, "removed-plugin", true, version))
        }
        assertSame(MobileGluesRenderer, selectRenderer(renderers, NGGL4ESRenderer.getUniqueIdentifier(), true, "26.4"))
        assertNull(selectRenderer(renderers, LTWRenderer.getUniqueIdentifier(), false, "26.4"))
        assertNull(selectRenderer(renderers, NGGL4ESRenderer.getUniqueIdentifier(), false, "26.4"))
        assertNull(selectRenderer(renderers, KopperZinkRenderer.getUniqueIdentifier(), false, "26.4"))
        assertNull(selectRenderer(renderers, MobileGluesRenderer.getUniqueIdentifier(), false, "1.16.5"))
        assertSame(SimpleFPEWrapperRenderer, selectRenderer(renderers, SimpleFPEWrapperRenderer.getUniqueIdentifier(), false, "1.7.10"))
    }

    @Test fun builtinsAreRegisteredWithoutChangingExistingDefaultOrPluginIdentifiers() {
        Renderers.init(reset = true)
        assertSame(NGGL4ESRenderer, Renderers.getRenderers().first())
        assertTrue(Renderers.getRenderers().containsAll(listOf(MobileGluesRenderer, SimpleFPEWrapperRenderer)))
        val ids = Renderers.getRenderers().map { it.getUniqueIdentifier() }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(MobileGluesRenderer.getUniqueIdentifier(), Renderers.getLegacyRendererIds()["builtin:mobileglues"])
    }

    @Test fun wrappersUseGlesAndNeverReceiveMesaOverrides() {
        for (renderer in listOf(MobileGluesRenderer, SimpleFPEWrapperRenderer)) {
            assertFalse(renderer.usesMesaEnvironment())
            assertNull(renderer.getMaxMCVersion())
            assertTrue(renderer.getDlopenLibrary().value.isEmpty())
        }
        assertEquals("libmobileglues.so", MobileGluesRenderer.getRendererLibrary())
        assertEquals("libmobileglues.so", MobileGluesRenderer.getRendererEGL())
        assertEquals("libSimpleFPEWrapper.so", SimpleFPEWrapperRenderer.getRendererLibrary())
        assertEquals("libEGL.so", SimpleFPEWrapperRenderer.getRendererEGL())
        val config = resolveRendererConfig("sfpew", SimpleFPEWrapperRenderer.configSpec, globalStore = MemoryRendererStore())
        assertEquals(mapOf("LIBGL_ES" to "3", "SFPEW_RELAXED_CONTEXT" to "1"), config.environment)
    }

    @Test fun upstreamArtifactsArePinnedAndContainEverySupportedNativeAbi() {
        val artifacts = listOf(
            Triple("MobileGlues", "libmobileglues.so", "08e901726be96558c3193ec61aad1d0543c7fb237fcbe5a553e4ac8e07f17612"),
            Triple("SimpleFPEWrapper", "libSimpleFPEWrapper.so", "d7b6fd641f34fb804caff84ae1a39f68ee9f684f6e764cbff8c83426a6ea90c2")
        )
        for ((name, library, hash) in artifacts) {
            val file = File("libs/$name-release.aar")
            assertEquals(hash, MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) })
            ZipFile(file).use { zip ->
                for ((abi, machine) in mapOf("arm64-v8a" to 183, "armeabi-v7a" to 40, "x86" to 3, "x86_64" to 62)) {
                    val bytes = zip.getInputStream(requireNotNull(zip.getEntry("jni/$abi/$library"))).use { it.readBytes() }
                    assertEquals(listOf(0x7f, 0x45, 0x4c, 0x46), bytes.take(4).map { it.toInt() })
                    assertEquals(machine, (bytes[18].toInt() and 0xff) or ((bytes[19].toInt() and 0xff) shl 8))
                }
            }
        }
    }

    @Test fun configOverridesCoerceInvalidValuesAndResetToDefaults() {
        val spec = SimpleFPEWrapperRenderer.configSpec
        val entry = spec.entries.single()
        val global = MemoryRendererStore()
        val local = MemoryRendererStore()
        val id = "sfpew"
        assertEquals(ConfigScalar.BooleanValue(true), resolveEntry(id, entry, local, global).value)
        global.putValue(id, entry.id, ConfigScalar.BooleanValue(false))
        assertEquals(ConfigScalar.BooleanValue(false), resolveEntry(id, entry, local, global).value)
        local.putValue(id, entry.id, ConfigScalar.BooleanValue(true))
        assertEquals(ConfigScalar.BooleanValue(true), resolveEntry(id, entry, local, global).value)
        local.removeRenderer(id)
        assertEquals(ConfigScalar.BooleanValue(false), resolveEntry(id, entry, local, global).value)
        global.removeRenderer(id)
        assertEquals(ConfigScalar.BooleanValue(true), resolveEntry(id, entry, local, global).value)
        val choice = MobileGluesRenderer.configSpec.entries.filterIsInstance<SingleChoiceEntry>().first()
        assertEquals(choice.defaultValue, choice.coerce(ConfigScalar.StringValue("invalid")))
        local.putValue(id, "removed-setting", ConfigScalar.IntValue(1))
        assertTrue(local.removeStaleEntries(id, spec))
        assertTrue(local.keys(id).isEmpty())
    }

    @Test fun defaultsDoNotOverwriteMobileGluesJsonAndExplicitSettingsDo() {
        val store = MemoryRendererStore()
        val id = "mg"
        val default = resolveRendererConfig(id, MobileGluesRenderer.configSpec, globalStore = store)
        assertTrue(default.jsonFields.isEmpty())
        assertEquals("3", default.environment["LIBGL_ES"])
        assertEquals("libmobileglues.so", default.environment["LIBGL_EGL"])
        store.putValue(id, "enableANGLE", ConfigScalar.IntValue(3))
        val explicit = resolveRendererConfig(id, MobileGluesRenderer.configSpec, globalStore = store)
        assertEquals(ConfigScalar.IntValue(3), explicit.jsonFields["enableANGLE"])
        store.removeRenderer(id)
        assertTrue(resolveRendererConfig(id, MobileGluesRenderer.configSpec, globalStore = store).jsonFields.isEmpty())
    }
}
