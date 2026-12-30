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

package com.movtery.zalithlauncher.components

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Source guards complement the coordinator/extractor tests without native/MMKV startup. */
class LazyRuntimeWiringTest {
    private fun source(path: String): String =
        File("src/main/java/com/movtery/zalithlauncher/$path").readText()

    @Test fun `splash routes imports without preparing or checking runtimes`() {
        val source = source("ui/activities/SplashActivity.kt")
        listOf("Unpack", "RuntimePreparation", "Components.entries", "Jre.entries", "runtimes")
            .forEach { assertFalse("Startup must not touch $it", source.contains(it)) }
        listOf("EXTRA_IMPORT_ACTION", "EXTRA_IMPORT_URI", "EXTRA_IMPORT_TYPE",
            "takePersistableUriPermission", "ACTION_SEND", "ACTION_VIEW",
            "resolveImportType", "swapToMain()").forEach { assertTrue(source.contains(it)) }
    }

    @Test fun `all installation and launch pipelines gate runtime consumers`() {
        for (path in listOf(
            "game/download/game/GameInstaller.kt",
            "game/download/modpack/install/ModPackInstaller.kt"
        )) {
            val source = source(path)
            val phase = source.indexOf("buildPhase {")
            val runtime = source.indexOf("task = RuntimePreparation.task(context)", phase)
            assertTrue(path, runtime > phase)
            assertTrue(path, runtime < source.indexOf("ClearTemp", phase))
        }
        val launch = source("game/launch/GameLaunchFlow.kt")
        assertTrue(launch.indexOf("RuntimePreparation.task(context)") < launch.indexOf("checkMods(version)"))
        for (name in listOf("GameLauncher", "JvmLauncher")) {
            val source = source("game/launch/$name.kt")
            val entry = source.indexOf("override suspend fun launch(")
            assertTrue(name, source.indexOf("RuntimePreparation.ensure(", entry) <
                source.indexOf("initLwjglComponent(", entry))
        }
        val jvm = source("game/download/jvm_server/GameJVMRunner.kt")
        val entry = jvm.indexOf("suspend fun startJvmServiceAndWaitExit(")
        assertTrue(jvm.indexOf("RuntimePreparation.ensure(", entry) <
            jvm.indexOf("startJvmService(", entry))
    }

    @Test fun `jar entry points do not reject deferred Java before launcher preparation`() {
        val activity = source("ui/activities/VMActivity.kt")
        val runJar = activity.substring(activity.indexOf("fun runJar("))
        assertFalse(runJar.contains("getExactJreName"))
        assertFalse(source("ui/screens/content/settings/JavaManageScreen.kt").contains("getExactJreName"))
        assertTrue(source("ui/screens/content/settings/JavaManageScreen.kt")
            .contains("?.getValue()?.takeIf { it.isNotEmpty() }"))
    }

}
