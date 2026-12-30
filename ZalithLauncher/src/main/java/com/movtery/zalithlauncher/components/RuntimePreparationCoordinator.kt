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

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.OverlappingFileLockException

/** Disk state, not a process-local "finished" flag, is the source of truth. */
internal data class RuntimePreparationStep(
    val name: String,
    val isReady: () -> Boolean,
    val prepare: suspend () -> Unit
)

data class RuntimePreparationProgress(val name: String, val completed: Int, val total: Int)

/**
 * Serializes writers, including writers in :game / :jvm. Waiting and work belong to
 * the caller's job: cancelling one waiter never cancels another caller's work.
 * The factory is deliberately lazy and runs under both locks.
 */
internal class RuntimePreparationCoordinator(private val lockFile: (() -> File)? = null) {
    private val mutex = Mutex()

    suspend fun prepare(
        steps: () -> List<RuntimePreparationStep>,
        onProgress: (RuntimePreparationProgress) -> Unit = {}
    ) = mutex.withLock {
        val file = lockFile?.invoke()
        if (file == null) {
            runSteps(steps(), onProgress)
        } else {
            file.parentFile?.mkdirs()
            RandomAccessFile(file, "rw").channel.use { channel ->
                var lock: java.nio.channels.FileLock? = null
                while (lock == null) {
                    currentCoroutineContext().ensureActive()
                    lock = try {
                        channel.tryLock()
                    } catch (_: OverlappingFileLockException) {
                        null
                    }
                    if (lock == null) delay(50)
                }
                try {
                    runSteps(steps(), onProgress)
                } finally {
                    lock.release()
                }
            }
        }
    }

    private suspend fun runSteps(
        steps: List<RuntimePreparationStep>,
        onProgress: (RuntimePreparationProgress) -> Unit
    ) {
        steps.forEachIndexed { index, step ->
            currentCoroutineContext().ensureActive()
            onProgress(RuntimePreparationProgress(step.name, index, steps.size))
            if (!step.isReady()) step.prepare()
            currentCoroutineContext().ensureActive()
            check(step.isReady()) { "Runtime preparation did not finish: ${step.name}" }
            onProgress(RuntimePreparationProgress(step.name, index + 1, steps.size))
        }
    }
}
