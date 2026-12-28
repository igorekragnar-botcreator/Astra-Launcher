/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.game.renderer

import com.movtery.zalithlauncher.game.renderer.renderers.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

class LTWRendererTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun officialArtifactAndCorrespondingSourceArePinned() {
        fun sha(file: File) = MessageDigest.getInstance("SHA-256")
            .digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        val aar = File("libs/ltw-release.aar")
        assertEquals("d16d2fb2b1477d45d389f9ccc5ec8c08040ac21db07f89b2a34d20d6ce9f34f1", sha(aar))
        assertEquals("a70a6ecb399b1395622467c444d500246e8fda8fcbd15ad37207e1179087076f",
            sha(File("../third_party/ltw/source.tar.gz")))
        ZipFile(aar).use { zip ->
            val machines = mapOf("arm64-v8a" to 183, "armeabi-v7a" to 40, "x86" to 3, "x86_64" to 62)
            machines.forEach { (abi, machine) ->
                val entry = requireNotNull(zip.getEntry("jni/$abi/libltw.so"))
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                assertEquals(listOf(0x7f, 0x45, 0x4c, 0x46), bytes.take(4).map { it.toInt() })
                assertEquals(machine, (bytes[18].toInt() and 0xff) or ((bytes[19].toInt() and 0xff) shl 8))
            }
        }
    }

    @Test fun optionalRendererRequiresBundledLibrary() {
        val dir = folder.newFolder()
        assertTrue(availableOptionalRenderers(dir).isEmpty())
        val ltw = java.io.File(dir, "libltw.so")
        ltw.mkdir()
        assertTrue(availableOptionalRenderers(dir).isEmpty())
        ltw.delete()
        ltw.writeBytes(byteArrayOf())
        assertEquals(listOf(LTWRenderer), availableOptionalRenderers(dir))
        java.io.File(dir, AstraGLRenderer.LIBRARY_NAME).writeBytes(byteArrayOf())
        assertEquals(listOf(AstraGLRenderer, LTWRenderer), availableOptionalRenderers(dir))
    }

    @Test fun usesGles3AndLtwForBothProcAndContextDispatch() {
        assertEquals("opengles3_ltw", LTWRenderer.getRendererId())
        assertEquals("libltw.so", LTWRenderer.getRendererLibrary())
        assertEquals("libltw.so", LTWRenderer.getRendererEGL())
        assertEquals(mapOf("LIBGL_ES" to "3", "LIBGL_EGL" to "libEGL.so"),
            LTWRenderer.getRendererEnv().value)
        assertTrue(LTWRenderer.getDlopenLibrary().value.isEmpty())
    }

    @Test fun mesaOverridesStayOffForGlesWrappers() {
        listOf(GL4ESRenderer, NGGL4ESRenderer, LTWRenderer).forEach {
            assertFalse(it.usesMesaEnvironment())
        }
        listOf(KopperZinkRenderer, FreedrenoRenderer, VirGLRenderer, PanfrostRenderer, AstraGLRenderer).forEach {
            assertTrue(it.usesMesaEnvironment())
        }
    }

    @Test fun ltwIsOptInAndExcludedOutsideTheGlfwCoreRange() {
        val registry = listOf(NGGL4ESRenderer, LTWRenderer)
        val id = LTWRenderer.getUniqueIdentifier()
        assertSame(NGGL4ESRenderer, selectRenderer(registry, "unknown", true, "1.21.4"))
        assertSame(LTWRenderer, selectRenderer(registry, id, false, "1.17"))
        assertSame(LTWRenderer, selectRenderer(registry, id, false, "26.2"))
        assertNull(selectRenderer(registry, id, false, "1.16.5"))
        assertNull(selectRenderer(registry, id, false, "26.3"))
        assertSame(NGGL4ESRenderer, selectRenderer(registry, id, true, "1.16.5"))
    }
}
