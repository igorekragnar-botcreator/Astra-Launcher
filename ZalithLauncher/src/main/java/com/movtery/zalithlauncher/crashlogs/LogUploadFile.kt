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

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

internal const val MAX_LOG_UPLOAD_BYTES = 2 * 1024 * 1024

/** Empty logs have nothing to share. Rechecked when the upload actually starts. */
internal fun canUploadLogFile(file: File): Boolean = try {
    file.exists() && file.isFile && file.canRead() &&
        file.length() in 1L..MAX_LOG_UPLOAD_BYTES.toLong()
} catch (_: SecurityException) {
    false
}

internal fun readLogForUpload(file: File): String {
    if (!canUploadLogFile(file)) {
        throw IOException("Log must be a readable, non-empty file no larger than 2 MiB.")
    }
    return file.inputStream().use(::readBoundedLog)
}

/** Read at most limit + 1 bytes, even if a log grows after the initial size check. */
internal fun readBoundedLog(input: InputStream): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = input.read(buffer, 0, minOf(buffer.size, MAX_LOG_UPLOAD_BYTES + 1 - output.size()))
        if (count == -1) break
        if (output.size() + count > MAX_LOG_UPLOAD_BYTES) {
            throw IOException("Log exceeds the 2 MiB upload limit.")
        }
        output.write(buffer, 0, count)
    }
    if (output.size() == 0) throw IOException("Log is empty.")
    return output.toString(Charsets.UTF_8.name())
}
