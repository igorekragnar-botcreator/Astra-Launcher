/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.crashlogs

import org.junit.Assert.*
import org.junit.Test

class LogSanitizerTest {
    @Test fun removesCredentialForms() {
        val input = """--accessToken secret1 --username Alex
            |{"access_token":"secret2","refreshToken":"secret3"}
            |Authorization: Bearer secret4
            |https://example.test?oauth_token=secret5&ok=yes
            |client_secret=secret6 password: secret7
            |https://login.test/callback?code=secret8&state=ok
            |eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.signature
        """.trimMargin()
        val result = LogSanitizer.sanitize(input)
        (1..8).forEach { assertFalse(result.contains("secret$it")) }
        assertFalse(result.contains("eyJ"))
        assertTrue(result.contains("--username Alex"))
        assertTrue(result.contains("&ok=yes"))
    }
    @Test fun removesPrivatePathsButRetainsDiagnosticLines() {
        val input = "at Game.run(Game.java:42)\n\"/home/alice/game/log\"\nC:\\Users\\Bob\\game\n/data/user/0/dev.astra.launcher/files\n/storage/emulated/0/Games\n/Users/carol/.minecraft\n/opt/java/lib"
        val result = LogSanitizer.sanitize(input, "/custom/home")
        listOf("alice", "Bob", "dev.astra", "Games", "carol").forEach { assertFalse(result.contains(it)) }
        assertTrue(result.contains("Game.java:42"))
        assertTrue(result.contains("/opt/java/lib"))
        assertEquals("[HOME]/log", LogSanitizer.sanitize("/custom/home/log", "/custom/home"))
    }
    @Test fun benignLogsAndRepeatedSanitizingAreStable() {
        val input = "OpenGL 4.6\njava.lang.RuntimeException at Game.java:12"
        assertEquals(input, LogSanitizer.sanitize(input))
        val sanitized = LogSanitizer.sanitize("access_token=abc")
        assertEquals(sanitized, LogSanitizer.sanitize(sanitized))
    }
    @Test(timeout = 3000) fun whitespaceOnlyCredentialValueDoesNotBacktrackQuadratically() {
        val input = "access_token" + " ".repeat(100_000)
        assertEquals(input, LogSanitizer.sanitize(input))
    }
}
