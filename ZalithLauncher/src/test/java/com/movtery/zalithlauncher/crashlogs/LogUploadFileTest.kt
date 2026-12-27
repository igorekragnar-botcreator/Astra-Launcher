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

package com.movtery.zalithlauncher.crashlogs

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

class LogUploadFileTest {
    @get:Rule val temp = TemporaryFolder()

    private fun assertRejected(file: File) {
        assertFalse(canUploadLogFile(file))
        assertThrows(IOException::class.java) { readLogForUpload(file) }
    }

    @Test fun missingFile() = assertRejected(File(temp.root, "missing.log"))
    @Test fun directory() = assertRejected(temp.newFolder("directory.log"))
    @Test fun emptyFile() = assertRejected(temp.newFile("empty.log"))
    @Test fun exactlyTwoMiB() {
        val file = temp.newFile("full.log").apply {
            writeBytes(ByteArray(MAX_LOG_UPLOAD_BYTES) { 'a'.code.toByte() })
        }
        assertTrue(canUploadLogFile(file))
        assertEquals(MAX_LOG_UPLOAD_BYTES, readLogForUpload(file).length)
    }
    @Test fun twoMiBPlusOne() = assertRejected(temp.newFile("large.log").apply {
        writeBytes(ByteArray(MAX_LOG_UPLOAD_BYTES + 1))
    })
    @Test fun smallUtf8Content() {
        val file = temp.newFile("utf8.log").apply { writeText("Ошибка: test") }
        assertTrue(canUploadLogFile(file))
        assertEquals("Ошибка: test", readLogForUpload(file))
    }
    @Test fun deletedAfterCheck() {
        val file = temp.newFile("deleted.log").apply { writeText("log") }
        assertTrue(canUploadLogFile(file))
        assertTrue(file.delete())
        assertRejected(file)
    }
    @Test fun growingInputIsBounded() {
        var bytesRead = 0
        val input = object : InputStream() {
            override fun read(): Int { bytesRead++; return 'a'.code }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                bytesRead += len
                b.fill('a'.code.toByte(), off, off + len)
                return len
            }
        }
        assertThrows(IOException::class.java) { readBoundedLog(input) }
        assertEquals(MAX_LOG_UPLOAD_BYTES + 1, bytesRead)
    }
    @Test fun emptyAfterOpeningIsRejected() {
        assertThrows(IOException::class.java) { readBoundedLog(ByteArrayInputStream(byteArrayOf())) }
    }
    @Test fun ioFailurePropagates() {
        val input = object : InputStream() {
            override fun read(): Int = throw IOException("fixture failure")
        }
        assertEquals("fixture failure",
            assertThrows(IOException::class.java) { readBoundedLog(input) }.message)
    }
}
