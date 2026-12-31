package com.movtery.zalithlauncher.core

/**
 * JNI bridge to the Go launch core (`go-core`, packaged as `libastra_core.so`).
 *
 * The Go side exports `Java_com_movtery_zalithlauncher_core_NativeCore_*`
 * symbols, so this package name, the object name and every method name below
 * are part of the ABI: rename them only together with `go-core/jni/export.go`.
 *
 * Conventions:
 *  - every `native*` call takes and returns UTF-8 JSON (see `go-core/docs/JNI.md`);
 *  - a failure is returned as `{"error":"..."}` instead of throwing;
 *  - long running work (download, game process) reports progress through
 *    [CoreCallback.onEvent] which is invoked from Go goroutines, i.e. from
 *    binder/worker threads, never from the Android main thread.
 *
 * The library is loaded lazily: check [isAvailable] before the first call so a
 * build without the `.so` (for example an x86 emulator) degrades gracefully.
 */
object NativeCore {

    /** Receives JSON events emitted by the Go core. Must be thread-safe. */
    fun interface CoreCallback {
        /** @param eventJson `{"type":"...","taskId":"...","sessionId":"...","data":{...}}` */
        fun onEvent(eventJson: String)
    }

    /** True when `libastra_core.so` exists for this ABI and was loaded. */
    val isAvailable: Boolean by lazy {
        try {
            System.loadLibrary("astra_core")
            true
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * Registers the callback and returns core info:
     * `{"coreVersion":"0.1.0","goVersion":"go1.27.5","goos":"android","goarch":"arm64","numCPU":8,"gomaxprocs":8}`.
     * Call once, early (for example from `Application.onCreate`).
     */
    external fun nativeInit(filesDir: String, callback: CoreCallback?): String

    /** Same info as [nativeInit] returns, without touching the callback. */
    external fun nativeVersion(): String

    /**
     * Resolves a version json into a flattened, launchable description.
     * Request:  `{"versionJson":"<fabric/forge/vanilla json>","parentJson":"<vanilla json or empty>"}`
     * Response: `{"id","type","mainClass","assets","assetIndex":{...},"client":{...},"libraries":[...],
     *             "jvmArgs":[...],"gameArgs":[...],"legacyArgs":"...","javaVersion":{...},"jarId":"1.21.4"}`
     * Pass the response string back as `resolved` to [nativePlanDownload] and [nativeBuildLaunch].
     */
    external fun nativeResolve(reqJson: String): String

    /**
     * Builds the download plan (client jar, libraries, natives, asset index, log config, assets).
     * Request:  `{"resolved":{...} | "versionJson"/"parentJson", "root":"/.../files/minecraft",
     *             "assetIndex":"<optional index json>", "mirror":false, "os":"linux","arch":"arm64"}`
     * Response: `{"tasks":[{"path","urls":[...],"sha1","size"}],"natives":[{"path","exclude":[...]}],"totalBytes":123}`
     */
    external fun nativePlanDownload(reqJson: String): String

    /**
     * Runs the parallel downloader (up to 16 workers) and extracts natives.
     * Request:  `{"dir":"/.../files/minecraft","tasks":[...],"natives":[...],"nativesDir":"...",
     *             "workers":16,"retries":3}`
     * Response: `{"downloaded":n,"skipped":n,"failed":n,"bytes":n,"elapsedMs":n,"errors":[...]}`
     * Emits `download_progress` and `download_done` events with `taskId`.
     */
    external fun nativeDownload(taskId: String, reqJson: String): String

    /** Cancels a running [nativeDownload] by its `taskId`. */
    external fun nativeCancel(taskId: String)

    /**
     * Builds the java command line (heap, G1GC flags, classpath, main class, game args).
     * Request:  `{"resolved":{...},"root":"...","javaPath":".../bin/java","account":{"username","uuid","accessToken","userType"},
     *             "memory":{"mode":"auto","deviceRamMb":8192},"gcProfile":"balanced","width":0,"height":0,
     *             "launcherName":"Astra","launcherVersion":"1.7.6","extraJvmArgs":[],"extraGameArgs":[]}`
     * Response: `{"javaPath","args":[...],"redactedArgs":[...],"mainClass","classpath":[...],"workDir",
     *             "memory":{"xmsMb","xmxMb","mode","reason"},"gcProfile","versionId"}`
     * `args` contains the access token: log only `redactedArgs`.
     */
    external fun nativeBuildLaunch(reqJson: String): String

    /**
     * Starts the game process and streams its output.
     * Request:  `{"sessionId":"...","command":{...from nativeBuildLaunch...},"dir":"...","logFile":".../logs/latest.log",
     *             "crashDir":".../crash-reports","ringLines":4000}`
     * Response: `{"sessionId":"...","pid":1234}`
     * Emits `game_started`, `game_log` (`data.stream`, `data.line`), `game_crash` (`data.crash`) and `game_exit`
     * (`data.exitCode`) events.
     */
    external fun nativeStartGame(reqJson: String): String

    /**
     * Stops a running game. `force = false` asks Minecraft to shut down cleanly
     * (`stop` on stdin, then SIGINT, then SIGKILL after the grace period).
     * Response: `{"sessionId":"...","stopping":true}`
     */
    external fun nativeStopGame(sessionId: String, force: Boolean): String

    /**
     * Reads a runtime's `release` file (or runs `java -version` as a fallback).
     * Response: `{"home","javaPath","version","major","arch","os","component","source"}`
     */
    external fun nativeDetectJava(javaHome: String): String

    /**
     * Scans a runtimes directory and picks the runtime for a version.
     * Request:  `{"runtimesDir":".../runtimes","requiredMajor":21,"component":"java-runtime-delta","arch":"arm64"}`
     * Response: same object as [nativeDetectJava].
     */
    external fun nativeSelectJava(reqJson: String): String

    /**
     * Returns the authoritative Go heap + G1GC policy for a real launch.
     * Request:  `{"mode":"manual"|"auto","ramMb":4096,"deviceRamMb":8192,"gcProfile":"balanced"}`
     * Response: `{"xmsMb","xmxMb","mode","reason","gcProfile","jvmArgs":[...],"source":"go-core"}`
     */
    external fun nativeLaunchPolicy(reqJson: String): String

    /**
     * Downloads one file with chunked Range requests, persistent resume,
     * adaptive concurrency/throttling and SHA1 verification.
     * Request:  `{"urls":[...],"target":"/abs/path","sha1":"...","size":123,"adaptive":true}`
     * Response: `{"downloaded":1,"skipped":0,"failed":0,"bytes":123,...}` or `{"error":"..."}`
     * Cancellable via [nativeCancel] using [taskId].
     */
    external fun nativeDownloadSingle(taskId: String, reqJson: String): String

    /**
     * Packages the log, recent crash reports and optional diagnosis into one
     * ZIP with access tokens and passwords masked.
     * Request:  `{"outputDir":"...","logFile":"...","crashDir":"...","diagnosis":{...}}`
     * Response: `{"zipPath":"...","bytes":123,"files":[...],"redactions":n}`
     */
    external fun nativeExportBundle(reqJson: String): String

    /**
     * Runs the Forge / NeoForge install processors (jarsplitter, installertools,
     * binarypatcher, ...) for an installer jar or a pre-extracted profile.
     * Request:  `{"javaPath":".../bin/java","installerJar":".../forge-installer.jar",
     *             "librariesDir":".../libraries","side":"client","workDir":"...","profileJson":"<optional>"}`
     * Response: `{"ran":n,"skipped":n,"verified":n,"log":["..."]}`
     * Emits `installer_processor_start`, `installer_processor_log` and
     * `installer_processor_done` events (`data.index`, `data.total`, `data.main`, `data.line`, `data.exitCode`).
     */
    external fun nativeRunProcessors(reqJson: String): String
}
