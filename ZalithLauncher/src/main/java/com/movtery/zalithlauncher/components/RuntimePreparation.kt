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

import android.content.Context
import com.movtery.zalithlauncher.components.jre.Jre
import com.movtery.zalithlauncher.components.jre.UnpackJnaTask
import com.movtery.zalithlauncher.components.jre.UnpackJreTask
import com.movtery.zalithlauncher.coroutine.Task
import com.movtery.zalithlauncher.path.PathManager
import com.movtery.zalithlauncher.setting.AllSettings
import com.movtery.zalithlauncher.ui.androidText
import com.movtery.zalithlauncher.utils.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The only entry point for preparing bundled JVMs and their supporting assets. */
object RuntimePreparation {
    private val coordinator = RuntimePreparationCoordinator {
        File(PathManager.DIR_COMPONENTS.parentFile, ".runtime-preparation.lock")
    }

    suspend fun ensure(
        context: Context,
        onProgress: (RuntimePreparationProgress) -> Unit = {}
    ) = prepare(context.applicationContext, null, onProgress)

    // A missing native needs repair even if an old version marker survived.
    internal suspend fun repairComponent(context: Context, component: Components) =
        prepare(context.applicationContext, component) {}

    private suspend fun prepare(
        context: Context,
        repair: Components?,
        onProgress: (RuntimePreparationProgress) -> Unit
    ) = withContext(Dispatchers.IO) {
        coordinator.prepare(
            steps = {
                buildList {
                    Components.entries.forEach { component ->
                        val task = UnpackComponentsTask(context, component)
                        var repaired = component != repair
                        add(RuntimePreparationStep(
                            component.displayName,
                            { repaired && task.checkState() == InstallableItem.State.FINISHED },
                            {
                                check(!task.isCheckFailed()) { "Missing component: ${component.assetsDir}" }
                                task.run()
                                repaired = true
                            }
                        ))
                    }
                    var runtimeCount = 0
                    Jre.entries.forEach { jre ->
                        val task = UnpackJreTask(context, jre)
                        // APKs can omit runtime packs for unsupported device architectures.
                        if (task.isArchSupported()) {
                            runtimeCount++
                            add(step(jre.jreName, task))
                        }
                    }
                    check(runtimeCount > 0) { "No bundled Java supports this architecture" }
                    add(step("JNA", UnpackJnaTask(context)))
                }
            },
            onProgress = {
                Logger.info("RuntimePreparation", "${it.name}: ${it.completed}/${it.total}")
                onProgress(it)
            }
        )
        // Preserve an explicit user selection, including an imported runtime.
        if (AllSettings.javaRuntime.getValue().isEmpty()) {
            AllSettings.javaRuntime.save(Jre.JRE_8.jreName)
        }
    }

    private fun step(name: String, task: AbstractUnpackTask) = RuntimePreparationStep(
        name,
        { task.checkState() == InstallableItem.State.FINISHED },
        { task.run() }
    )

    /** Existing task UI supplies cancellation and localized unpack wording. */
    fun task(context: Context): Task = Task.runTask(dispatcher = Dispatchers.IO, task = { task ->
        ensure(context) {
            task.updateMessage(androidText(it.name))
            task.updateProgress(if (it.total == 0) 1f else it.completed.toFloat() / it.total)
        }
    })
}
