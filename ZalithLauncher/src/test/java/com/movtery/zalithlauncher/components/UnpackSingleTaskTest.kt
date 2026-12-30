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

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class UnpackSingleTaskTest {
    @Test fun `checks are repeatable read only and success marker is written last`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dir = File(context.cacheDir, "unpack-repeatable").apply { deleteRecursively(); mkdirs() }
        val task = object : UnpackSingleTask(context, dir, "components/launcher", "launcher") {
            override suspend fun moreProgress(file: File) {
                assertFalse(File(dir, "launcher/version").exists())
            }
        }
        val sentinel = File(dir, "launcher/sentinel").apply { parentFile!!.mkdirs(); writeText("preserve") }
        repeat(2) { assertEquals(InstallableItem.State.NOT_STARTED, task.checkState()) }
        assertTrue(sentinel.isFile)
        task.run()
        repeat(2) { assertEquals(InstallableItem.State.FINISHED, task.checkState()) }
        File(dir, "launcher/version").writeText("outdated")
        repeat(2) { assertEquals(InstallableItem.State.PENDING, task.checkState()) }
        assertTrue(File(dir, "launcher/version").isFile)
    }

    @Test fun `failure and cancellation never leave version marker and retry is safe`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        for (cancel in listOf(false, true)) {
            val dir = File(context.cacheDir, "unpack-failure-$cancel").apply { deleteRecursively(); mkdirs() }
            var shouldFail = true
            val task = object : UnpackSingleTask(context, dir, "components/launcher", "launcher") {
                override suspend fun moreProgress(file: File) {
                    if (shouldFail) {
                        if (cancel) throw CancellationException("cancel")
                        throw IOException("disk full")
                    }
                }
            }
            try {
                task.run()
                fail("Must propagate failure")
            } catch (_: IOException) {
                assertFalse(cancel)
            } catch (_: CancellationException) {
                assertTrue(cancel)
            }
            assertFalse(File(dir, "launcher/version").exists())
            assertEquals(InstallableItem.State.NOT_STARTED, task.checkState())
            shouldFail = false
            task.run()
            assertEquals(InstallableItem.State.FINISHED, task.checkState())
        }
    }
}
