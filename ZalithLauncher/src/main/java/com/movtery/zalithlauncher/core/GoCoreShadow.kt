package com.movtery.zalithlauncher.core

import org.json.JSONObject

/**
 * Phase 1 of the go-core migration: shadow mode.
 *
 * Calls `nativeResolve` + `nativeBuildLaunch` with the same inputs the Kotlin
 * launcher is using and logs a structural diff against the args Kotlin is about
 * to hand to the JVM. Nothing here affects the real launch: every failure is
 * swallowed and reported as a single log line, so a missing `.so`, an unknown
 * version format or a Go-side bug can never break starting the game.
 *
 * The comparison is intentionally tolerant: the Kotlin command carries
 * app-specific pieces the Go core does not know about (mio.Wrapper, cacio
 * agents, LWJGL component jars, authlib-injector), so those show up as
 * "onlyKotlin" and are expected. What matters is that Go resolves the same
 * version, picks the same heap and produces the same game arguments.
 */
object GoCoreShadow {

    /**
     * @param gameJson version.json text (the resolved/merged manifest json)
     * @param parentJson vanilla version.json when [gameJson] has inheritsFrom
     * @param kotlinArgs args Kotlin is about to use (without the leading java binary)
     * @param log sink for the report lines (already prefixed with `[go-core][shadow]`)
     */
    fun probe(
        gameJson: String,
        parentJson: String?,
        versionId: String,
        root: String,
        javaPath: String,
        clientJar: String,
        nativesDir: String,
        username: String,
        uuid: String,
        accessToken: String,
        memoryMb: Int,
        launcherName: String,
        launcherVersion: String,
        kotlinArgs: List<String>,
        log: (String) -> Unit,
    ) {
        if (!NativeCore.isAvailable) return
        runCatching {
            val resolveReq = JSONObject()
                .put("versionJson", gameJson)
                .put("parentJson", parentJson ?: "")
            val resolved = JSONObject(NativeCore.nativeResolve(resolveReq.toString()))
            val resolveError = resolved.optString("error")
            if (resolveError.isNotEmpty()) {
                log("[go-core][shadow] resolve failed: $resolveError")
                return
            }

            val launchReq = JSONObject()
                .put("resolved", resolved)
                .put("versionId", versionId)
                .put("root", root)
                .put("javaPath", javaPath)
                .put("clientJar", clientJar)
                .put("nativesDir", nativesDir)
                .put(
                    "account",
                    JSONObject()
                        .put("username", username)
                        .put("uuid", uuid)
                        .put("accessToken", accessToken)
                        .put("userType", "msa"),
                )
                .put("memory", JSONObject().put("mode", "manual").put("minMb", memoryMb).put("maxMb", memoryMb))
                .put("gcProfile", "balanced")
                .put("launcherName", launcherName)
                .put("launcherVersion", launcherVersion)
                .put("os", "linux")
                .put("arch", "arm64")
            val go = JSONObject(NativeCore.nativeBuildLaunch(launchReq.toString()))
            val buildError = go.optString("error")
            if (buildError.isNotEmpty()) {
                log("[go-core][shadow] buildLaunch failed: $buildError")
                return
            }

            compare(kotlinArgs, go, accessToken).forEach(log)
        }.onFailure { t ->
            log("[go-core][shadow] probe error: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun compare(kotlinArgs: List<String>, go: JSONObject, accessToken: String): List<String> {
        fun mask(value: String): String =
            if (accessToken.isNotEmpty() && accessToken != "0" && value.contains(accessToken)) {
                value.replace(accessToken, "***")
            } else {
                value
            }

        val out = ArrayList<String>()
        fun line(text: String) {
            out.add("[go-core][shadow] $text")
        }

        val goArgs = go.optJSONArray("args")?.let { arr -> List(arr.length()) { arr.optString(it) } } ?: emptyList()
        val goMain = go.optString("mainClass")
        val goCp = go.optJSONArray("classpath")?.let { arr -> List(arr.length()) { arr.optString(it) } } ?: emptyList()
        val goMem = go.optJSONObject("memory")

        line(
            "resolved: id=${go.optString("versionId")} mainClass=$goMain " +
                "goArgs=${goArgs.size} kotlinArgs=${kotlinArgs.size} " +
                "goHeap=${goMem?.optInt("xmsMb")}/${goMem?.optInt("xmxMb")}MB (${goMem?.optString("reason")})",
        )

        // Heap flags: Kotlin adds -Xms/-Xmx later in Launcher.progressFinalUserArgs, so
        // they may be missing from the list we compare here.
        val kXms = kotlinArgs.firstOrNull { it.startsWith("-Xms") } ?: "(set by Launcher)"
        val kXmx = kotlinArgs.firstOrNull { it.startsWith("-Xmx") } ?: "(set by Launcher)"
        val gXms = goArgs.firstOrNull { it.startsWith("-Xms") } ?: "?"
        val gXmx = goArgs.firstOrNull { it.startsWith("-Xmx") } ?: "?"
        line("heap: kotlin $kXms $kXmx | go $gXms $gXmx")

        // -D properties
        val kProps = kotlinArgs.filter { it.startsWith("-D") }.map { it.substringBefore('=') }.toSet()
        val gProps = goArgs.filter { it.startsWith("-D") }.map { it.substringBefore('=') }.toSet()
        line("jvm -D: common=${(kProps intersect gProps).size} onlyKotlin=${(kProps - gProps).size} onlyGo=${(gProps - kProps).size}")
        val onlyGoProps = (gProps - kProps).take(8)
        if (onlyGoProps.isNotEmpty()) line("  onlyGo -D: ${onlyGoProps.joinToString(", ")}")

        // Classpath
        val kCp = kotlinArgs.let { args ->
            val idx = args.indexOf("-cp")
            if (idx >= 0) args.getOrNull(idx + 1)?.split(":")?.filter { it.isNotBlank() }?.toSet() ?: emptySet() else emptySet()
        }
        val gCp = goCp.toSet()
        val cpOnlyGo = gCp - kCp
        val cpOnlyKotlin = kCp - gCp
        line(
            "classpath: common=${(gCp intersect kCp).size} onlyKotlin=${cpOnlyKotlin.size} onlyGo=${cpOnlyGo.size} " +
                "(kotlin=${kCp.size} go=${gCp.size})",
        )
        if (cpOnlyGo.isNotEmpty()) {
            line("  onlyGo cp: ${cpOnlyGo.take(6).joinToString("; ") { it.substringAfterLast('/') }}")
        }
        if (cpOnlyKotlin.isNotEmpty()) {
            line("  onlyKotlin cp: ${cpOnlyKotlin.take(6).joinToString("; ") { it.substringAfterLast('/') }}")
        }

        // Game arguments after the main class. Kotlin runs through mio.Wrapper first, so
        // its args contain both the wrapper and the real main class.
        val kMainIdx = kotlinArgs.indexOf(goMain)
        val gMainIdx = goArgs.indexOf(goMain)
        val kGame = if (kMainIdx >= 0) kotlinArgs.drop(kMainIdx + 1) else emptyList()
        val gGame = if (gMainIdx >= 0) goArgs.drop(gMainIdx + 1) else emptyList()
        val kGameSet = kGame.toSet()
        val gGameSet = gGame.toSet()
        line("game args: kotlin=${kGame.size} go=${gGame.size} onlyKotlin=${(kGameSet - gGameSet).size} onlyGo=${(gGameSet - kGameSet).size}")
        val goOnlyGame = (gGameSet - kGameSet).take(8)
        if (goOnlyGame.isNotEmpty()) line("  onlyGo game: ${goOnlyGame.joinToString(" ") { mask(it) }}")
        val kOnlyGame = (kGameSet - gGameSet).take(8)
        if (kOnlyGame.isNotEmpty()) line("  onlyKotlin game: ${kOnlyGame.joinToString(" ") { mask(it) }}")
        if (kMainIdx < 0) line("  kotlin args do not contain the Go main class '$goMain'")

        return out
    }
}
