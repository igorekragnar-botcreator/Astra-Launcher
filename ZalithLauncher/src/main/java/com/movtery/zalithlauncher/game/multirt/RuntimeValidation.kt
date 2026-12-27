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

import java.io.File
import java.io.IOException

/** Fail before native startup rather than silently ignoring an explicit version choice. */
internal fun requireValidSelectedRuntime(
    name: String,
    directory: File,
    runtime: Runtime,
    compatible: Boolean
): String {
    fun invalid(): Nothing = throw IOException(
        "Selected Java runtime '$name' is missing, damaged or incompatible. " +
            "Reinstall it or choose another Java runtime in this version's settings."
    )
    if (name.isBlank() || name == "." || name == ".." || '/' in name || '\\' in name ||
        !directory.isDirectory || !File(directory, "release").isFile ||
        runtime.versionString.isNullOrBlank() || runtime.javaVersion <= 0 || !compatible
    ) invalid()

    // Match the Java 8, JDK 8 and modern JRE layouts used by Launcher.
    val architectures = if (runtime.arch in listOf("x86", "i386", "i486", "i586")) {
        listOf("i386", "i486", "i586")
    } else listOfNotNull(runtime.arch)
    val rootLib = File(directory, "lib")
    val arch = architectures.lastOrNull { File(rootLib, it).isDirectory }
    val lib = arch?.let { File(rootLib, it) } ?: rootLib
    val vmLib = if (runtime.isJDK8) {
        File(directory, "jre/lib" + (arch?.let { "/$it" } ?: ""))
    } else lib
    fun File.usable() = isFile && canRead() && length() > 0
    val jli = listOf(File(lib, "jli/libjli.so"), File(lib, "libjli.so"))
    val jvm = listOf(File(vmLib, "server/libjvm.so"), File(vmLib, "client/libjvm.so"))
    if (jli.none { it.usable() } || jvm.none { it.usable() }) invalid()
    return name
}
