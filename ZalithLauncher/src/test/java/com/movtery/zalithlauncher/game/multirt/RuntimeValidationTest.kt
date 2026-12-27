/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0.txt>.
 */

package com.movtery.zalithlauncher.game.multirt

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class RuntimeValidationTest {
    @get:Rule val temp = TemporaryFolder()
    private val runtime = Runtime("selected", "21.0.1", "aarch64", 21, false, false)
    private fun fixture(jdk8: Boolean = false, arch: String? = null): File {
        val dir = temp.newFolder()
        val lib = "lib" + (arch?.let { "/$it" } ?: "")
        for (path in listOf("release", "$lib/jli/libjli.so",
            (if (jdk8) "jre/" else "") + "$lib/server/libjvm.so")) {
            File(dir, path).apply { parentFile!!.mkdirs(); writeText("fixture") }
        }
        return dir
    }
    private fun reject(dir: File, rt: Runtime = runtime, compatible: Boolean = true) {
        val error = assertThrows(IOException::class.java) {
            requireValidSelectedRuntime("selected", dir, rt, compatible)
        }
        assertTrue(error.message!!.contains("selected"))
        assertTrue(error.message!!.contains("Reinstall"))
    }
    @Test fun validRuntimeIsKept() {
        assertEquals("selected", requireValidSelectedRuntime("selected", fixture(), runtime, true))
    }
    @Test fun missingDirectory() = reject(File(temp.root, "removed"))
    @Test fun missingRelease() {
        val dir = fixture()
        File(dir, "release").delete()
        reject(dir)
    }
    @Test fun corruptMetadata() = reject(fixture(), Runtime("selected"))
    @Test fun invalidMajorVersion() = reject(fixture(), runtime.copy(javaVersion = 0))
    @Test fun incompatibleArchitecture() = reject(fixture(), compatible = false)
    @Test fun missingJvm() {
        val dir = fixture()
        File(dir, "lib/server/libjvm.so").delete()
        reject(dir)
    }
    @Test fun emptyJli() {
        val dir = fixture()
        File(dir, "lib/jli/libjli.so").writeBytes(byteArrayOf())
        reject(dir)
    }
    @Test fun jdk8Layout() {
        assertEquals("selected", requireValidSelectedRuntime(
            "selected", fixture(jdk8 = true, arch = "aarch64"),
            runtime.copy(javaVersion = 8, isJDK8 = true), true))
    }
    @Test fun java8ClientLayout() {
        val dir = fixture(arch = "i386")
        val server = File(dir, "lib/i386/server/libjvm.so")
        File(dir, "lib/i386/client/libjvm.so").apply {
            parentFile!!.mkdirs(); server.renameTo(this)
        }
        assertEquals("selected", requireValidSelectedRuntime(
            "selected", dir, runtime.copy(javaVersion = 8, arch = "i386"), true))
    }
}
