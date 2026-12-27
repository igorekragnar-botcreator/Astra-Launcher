/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.crashlogs

/**
 * Best-effort privacy filter for public diagnostics, not a guarantee that arbitrary mod
 * output is anonymous. Keep the original local file unchanged.
 */
internal object LogSanitizer {
    private const val REDACTED = "[REDACTED]"
    private val authorization = Regex("""(?i)(\b(?:authorization|proxy-authorization)\s*[:=]\s*["']?(?:Bearer|Basic)\s+)[^\s"',;}]+""")
    private val credentials = Regex("""(?i)((?:--)?\b(?:access[_-]?token|refresh[_-]?token|id[_-]?token|oauth[_-]?token|client[_-]?secret|password|authorization|token)\b["']?(?:\s*[:=]\s*|\s+)["']?)[^\s"',;&}]+""")
    private val oauthCode = Regex("""(?i)([?&]code=)[^&\s"'#]+""")
    private val jwt = Regex("""\beyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\b""")
    private val privatePaths = Regex("""(?i)(?:[a-z]:[\\/]+(?:Users|Documents and Settings)[\\/]+[^"'<>|\r\n,;]+|/(?:home|Users|root|data/(?:user/\d+|data)|storage/(?:emulated/\d+|self/primary)|sdcard|mnt/sdcard)/[^"'<>\r\n,;]+)""")

    fun sanitize(content: String, home: String? = System.getProperty("user.home")): String {
        var result = authorization.replace(content) { it.groupValues[1] + REDACTED }
        result = credentials.replace(result) { it.groupValues[1] + REDACTED }
        result = oauthCode.replace(result) { it.groupValues[1] + REDACTED }
        result = jwt.replace(result, REDACTED)
        if (!home.isNullOrBlank() && home != "/" && home != "\\") {
            result = result.replace(home, "[HOME]")
        }
        return privatePaths.replace(result, "[PRIVATE_PATH]")
    }
}
