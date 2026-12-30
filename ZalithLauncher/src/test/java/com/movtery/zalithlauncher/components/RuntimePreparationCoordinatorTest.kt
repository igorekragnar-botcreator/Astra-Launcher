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
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class RuntimePreparationCoordinatorTest {
    @Test fun `construction and unused preparation never touch assets`() {
        var opened = false
        RuntimePreparationCoordinator { opened = true; File("unused") }
        assertFalse(opened)
    }

    @Test fun `concurrent callers prepare once and all see completed progress`() = runBlocking {
        val coordinator = RuntimePreparationCoordinator()
        var ready = false
        var runs = 0
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val steps = {
            listOf(RuntimePreparationStep("JVM", { ready }, {
                runs++
                entered.complete(Unit)
                release.await()
                ready = true
            }))
        }
        val events = mutableListOf<RuntimePreparationProgress>()
        val first = async { coordinator.prepare(steps) }
        entered.await()
        val second = async { coordinator.prepare(steps, events::add) }
        yield()
        release.complete(Unit)
        awaitAll(first, second)
        assertEquals(1, runs)
        assertEquals(RuntimePreparationProgress("JVM", 1, 1), events.last())
    }

    @Test fun `failed task does not complete and retry resumes only missing steps`() = runBlocking {
        var firstReady = false
        var secondReady = false
        var firstRuns = 0
        var secondRuns = 0
        val coordinator = RuntimePreparationCoordinator()
        val steps = {
            listOf(
                RuntimePreparationStep("Components", { firstReady }, { firstRuns++; firstReady = true }),
                RuntimePreparationStep("JVM", { secondReady }, {
                    if (++secondRuns == 1) throw IOException("disk full")
                    secondReady = true
                })
            )
        }
        val progress = mutableListOf<RuntimePreparationProgress>()
        try {
            coordinator.prepare(steps, progress::add)
            fail("Failure must escape")
        } catch (_: IOException) {}
        assertFalse(secondReady)
        assertFalse(progress.any { it.completed == it.total })
        coordinator.prepare(steps)
        assertEquals(1, firstRuns)
        assertEquals(2, secondRuns)
    }

    @Test fun `cancelled owner unlocks for waiting retry`() = runBlocking {
        val coordinator = RuntimePreparationCoordinator()
        var ready = false
        val entered = CompletableDeferred<Unit>()
        val first = launch {
            coordinator.prepare({
                listOf(RuntimePreparationStep("JVM", { ready }, {
                    entered.complete(Unit)
                    awaitCancellation()
                }))
            })
        }
        entered.await()
        val retry = async {
            coordinator.prepare({ listOf(RuntimePreparationStep("JVM", { ready }, { ready = true })) })
        }
        first.cancelAndJoin()
        retry.await()
        assertTrue(ready)
    }

    @Test fun `cancelling waiter does not cancel owner`() = runBlocking {
        val coordinator = RuntimePreparationCoordinator()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var ready = false
        val steps = { listOf(RuntimePreparationStep("JVM", { ready }, {
            entered.complete(Unit)
            release.await()
            ready = true
        })) }
        val owner = async { coordinator.prepare(steps) }
        entered.await()
        val waiter = launch { coordinator.prepare(steps) }
        yield()
        waiter.cancelAndJoin()
        release.complete(Unit)
        owner.await()
        assertTrue(ready)
    }

    @Test fun `separate coordinators share filesystem lock and recheck disk`() = runBlocking {
        val dir = Files.createTempDirectory("runtime-lock").toFile()
        try {
            val marker = File(dir, "ready")
            val file = { File(dir, "prepare.lock") }
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            var runs = 0
            val steps = { listOf(RuntimePreparationStep("JVM", { marker.isFile }, {
                runs++
                entered.complete(Unit)
                release.await()
                marker.writeText("ok")
            })) }
            val first = async { RuntimePreparationCoordinator(file).prepare(steps) }
            entered.await()
            val second = async { RuntimePreparationCoordinator(file).prepare(steps) }
            yield()
            release.complete(Unit)
            awaitAll(first, second)
            assertEquals(1, runs)
            marker.delete()
            RuntimePreparationCoordinator(file).prepare({
                listOf(RuntimePreparationStep("JVM", { marker.isFile }, { runs++; marker.writeText("ok") }))
            })
            assertEquals(2, runs)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun `returning without ready state is failure not success`() = runBlocking {
        try {
            RuntimePreparationCoordinator().prepare({
                listOf(RuntimePreparationStep("JVM", { false }, {}))
            })
            fail("Expected unfinished task failure")
        } catch (_: IllegalStateException) {}
    }
}
