# JNI bridge

## Symbol naming

Kotlin declares the functions on the object
`com.movtery.zalithlauncher.core.NativeCore`. JNI resolves `external fun foo`
to `Java_com_movtery_zalithlauncher_core_NativeCore_foo`, so the Go exports in
`jni/export.go` are named accordingly:

```
Java_com_movtery_zalithlauncher_core_NativeCore_nativeInit
Java_com_movtery_zalithlauncher_core_NativeCore_nativeVersion
Java_com_movtery_zalithlauncher_core_NativeCore_nativeResolve
Java_com_movtery_zalithlauncher_core_NativeCore_nativePlanDownload
Java_com_movtery_zalithlauncher_core_NativeCore_nativeDownload
Java_com_movtery_zalithlauncher_core_NativeCore_nativeCancel
Java_com_movtery_zalithlauncher_core_NativeCore_nativeBuildLaunch
Java_com_movtery_zalithlauncher_core_NativeCore_nativeStartGame
Java_com_movtery_zalithlauncher_core_NativeCore_nativeStopGame
Java_com_movtery_zalithlauncher_core_NativeCore_nativeDetectJava
Java_com_movtery_zalithlauncher_core_NativeCore_nativeSelectJava
```

Rules:

- The package (`com.movtery.zalithlauncher.core`), the class name and the method
  names are part of the ABI. Renaming any of them requires renaming the Go
  exports too (underscores in names would also need `_1` escaping — avoid them).
- No overloads: JNI long names do not encode signatures.
- `JNI_OnLoad` is defined in `jni/jni_helpers.c` and caches the `JavaVM*`.

Check the exports of a built library:

```
llvm-nm -D --defined-only dist/arm64-v8a/libastra_core.so | grep Java_com_movtery
llvm-readelf -lW dist/arm64-v8a/libastra_core.so | grep LOAD   # expect Align 0x4000
```

## Conventions

- All strings are UTF-8 JSON. Go converts with `astra_jstring_to_utf8` /
  `astra_new_string`, which handle surrogate pairs (emoji) correctly — ART's
  `GetStringUTFChars`/`NewStringUTF` (modified UTF-8) is deliberately not used.
- A failed call returns `{"error":"message"}` with HTTP-like success semantics:
  no exceptions are thrown across JNI.
- Calls are synchronous and may block (download, `nativeStartGame` until the
  process is spawned). Never call them on the Android main thread.
- Events are delivered on Go goroutines. `astra_emit` attaches the calling
  thread to the JVM, calls `CoreCallback.onEvent(String)`, clears any Java
  exception and detaches. The callback must be thread-safe and must not block.

## Functions

### `nativeInit(filesDir: String, callback: CoreCallback?): String`

Stores the callback as a global ref, limits the Go heap of the launcher
process (`GOGC=50`, soft memory limit 96 MB — the game runs in its own
process) and returns:

```json
{"coreVersion":"0.1.0","goVersion":"go1.27.5","goos":"android","goarch":"arm64","numCPU":8,"gomaxprocs":8}
```

### `nativeVersion(): String`

Same object without touching the callback.

### `nativeResolve(reqJson): String`

Request:

```json
{"versionJson":"<version.json text>","parentJson":"<vanilla version.json text or empty>"}
```

`versionJson` is the most specific file (Fabric profile, Forge/NeoForge version
json or vanilla). When it has `inheritsFrom`, `parentJson` is required.
Response: `manifest.Resolved` —

```json
{"id":"fabric-loader-0.16.9-1.21.4","type":"release","mainClass":"net.fabricmc...KnotClient",
 "assets":"19","assetIndex":{"id":"19","sha1":"...","size":1,"totalSize":2,"url":"..."},
 "client":{"sha1":"...","size":1,"url":"..."},
 "libraries":[{"name":"org.ow2.asm:asm:9.7","url":"https://maven.fabricmc.net/"}],
 "jvmArgs":["-Djava.library.path=${natives_directory}",{"rules":[...],"value":["--demo"]}],
 "gameArgs":[...],"legacyArgs":"","javaVersion":{"component":"java-runtime-delta","majorVersion":21},
 "logging":{...},"jarId":"1.21.4"}
```

`jarId` is the version id whose client jar must be used (the vanilla base for
modded versions). Pass this whole object back as `resolved`.

### `nativePlanDownload(reqJson): String`

Request (either `resolved` or `versionJson`/`parentJson`):

```json
{"resolved":{...},"root":"/data/user/0/dev.astra.launcher/files/minecraft",
 "assetIndex":"<optional asset index json>","mirror":false,"os":"linux","arch":"arm64"}
```

Response:

```json
{"tasks":[{"path":"libraries/org/ow2/asm/asm/9.6/asm-9.6.jar",
           "urls":["https://libraries.minecraft.net/...","https://bmclapi2.bangbang93.com/maven/..."],
           "sha1":"...","size":12345}],
 "natives":[{"path":"libraries/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar","exclude":["META-INF/"]}],
 "totalBytes":123456}
```

All `path`s are relative to `root` and use forward slashes. `mirror: true`
appends a BMCLAPI fallback URL to tasks whose host has a known mirror; the
official URL is always first.

### `nativeDownload(taskId, reqJson): String`

Request:

```json
{"dir":"/.../minecraft","tasks":[...],"natives":[...],"nativesDir":"/.../versions/1.21.4/natives-arm64",
 "workers":16,"retries":3}
```

`workers` defaults to 16 and is clamped to 16. Response:

```json
{"downloaded":812,"skipped":3,"failed":0,"bytes":73400320,"elapsedMs":41000,"errors":[{"path":"...","err":"..."}]}
```

Files that already match size + SHA1 are skipped. Downloads stream into
`<name>.part`, are verified, then renamed. Natives jars are extracted into
`nativesDir` (skipping `exclude` prefixes, rejecting path traversal, `.so` gets
mode 0755). Extraction failures are reported in `errors` with `failed` incremented.

Events (with `taskId`): `download_progress` (`data` = `{totalFiles, doneFiles,
failedFiles, skippedFiles, totalBytes, doneBytes, currentPath}`, throttled to
10/s) and `download_done` (`data` = the response object).

### `nativeCancel(taskId)`

Cancels the context of a running download; `nativeDownload` returns
`{"error":"context canceled"}` after emitting `download_done`.

### `nativeBuildLaunch(reqJson): String`

Request:

```json
{"resolved":{...},"root":"/.../minecraft","versionId":"1.21.4",
 "javaPath":"/.../runtimes/java-runtime-delta/bin/java",
 "account":{"username":"Steve","uuid":"...","accessToken":"...","userType":"msa"},
 "memory":{"mode":"auto","deviceRamMb":8192},
 "gcProfile":"balanced","width":0,"height":0,"demo":false,
 "launcherName":"Astra","launcherVersion":"1.7.6",
 "extraJvmArgs":[],"extraGameArgs":[],"features":{},
 "os":"linux","arch":"arm64"}
```

Optional fields: `versionId` (defaults to `resolved.id`), `nativesDir`
(defaults to `<root>/versions/<versionId>/natives-<arch>`), `clientJar`
(defaults to `<root>/versions/<jarId>/<jarId>.jar`), `memory` (defaults to auto
with unknown RAM → 1024 MB), `gcProfile` (defaults to `balanced`).

Response (`launch.Command`):

```json
{"javaPath":"...","args":["-Xms1792M","-Xmx3648M","-XX:+UnlockExperimentalVMOptions","-XX:+UseG1GC",...,
  "net.minecraft.client.main.Main","--username","Steve","--accessToken","..."],
 "redactedArgs":["...","--accessToken","***"],
 "mainClass":"net.minecraft.client.main.Main","classpath":[".../libraries/...jar",".../1.21.4.jar"],
 "workDir":".../versions/1.21.4","memory":{"xmsMb":1792,"xmxMb":3648,"mode":"auto","reason":"..."},
 "gcProfile":"balanced","versionId":"1.21.4"}
```

`args` contains the access token — log only `redactedArgs`.

### `nativeStartGame(reqJson): String`

Request:

```json
{"sessionId":"s1","command":{...from nativeBuildLaunch...},"dir":"/.../versions/1.21.4",
 "env":["KEY=VALUE"],"logFile":"/.../logs/latest.log","crashDir":"/.../crash-reports","ringLines":4000}
```

Response: `{"sessionId":"s1","pid":12345}`. Events (with `sessionId`):

| Event | `data` |
|---|---|
| `game_started` | `{"type":"started","sessionId":"s1","pid":12345}` |
| `game_log` | `{"type":"log","sessionId":"s1","stream":"stdout\|stderr","line":"..."}` |
| `game_crash` | `{"type":"crash","sessionId":"s1","exitCode":1,"crash":{Diagnostic}}` |
| `game_exit` | `{"type":"exit","sessionId":"s1","exitCode":0}` |

`Diagnostic`:

```json
{"sessionId":"s1","timestamp":"2026-12-30T10:00:00Z","exitCode":1,
 "category":"out_of_memory|native_crash|graphics|java_exception|killed|unknown",
 "summary":"...","signatures":["oom:java.lang.outofmemoryerror"],
 "hints":["..."],"crashReport":"---- Minecraft Crash Report ----\n...",
 "tail":["...last 80 lines..."],
 "logFile":".../crash-reports/astra-s1-20261230-150405.log",
 "reportFile":".../crash-reports/astra-s1-20261230-150405.json"}
```

The full combined log is also written to `logFile` (truncated on start).

### `nativeStopGame(sessionId, force): String`

`force=false` writes `stop\n` to stdin, waits 10 s, sends SIGINT, waits 3 s,
then kills. `force=true` kills immediately. Response:
`{"sessionId":"s1","stopping":true}`.

### `nativeDetectJava(javaHome): String`

Reads `<home>/release` (`JAVA_VERSION`, `OS_ARCH`, `OS_NAME`) or falls back to
`bin/java -version`. Response:

```json
{"home":".../runtimes/java-runtime-delta","javaPath":".../bin/java","version":"21.0.5",
 "major":21,"arch":"aarch64","os":"Linux","component":"java-runtime-delta","source":"release"}
```

### `nativeSelectJava(reqJson): String`

Request: `{"runtimesDir":"/.../runtimes","requiredMajor":21,"component":"java-runtime-delta","arch":"arm64"}`

Scans `runtimesDir` (one sub-directory per runtime), filters by architecture,
prefers an exact major match with the requested component name, otherwise the
smallest newer runtime, otherwise returns `{"error":"javaruntime: no java
runtime for major N (installed: ...)"}`.

### `nativeRunProcessors(reqJson): String`

Runs the Forge / NeoForge install processors (jarsplitter, installertools,
binarypatcher, …) described by `install_profile.json`. Request:

```json
{"javaPath":".../bin/java","installerJar":".../forge-installer.jar",
 "librariesDir":".../libraries","side":"client","workDir":"...","profileJson":"<optional>"}
```

`installerJar` is required unless `profileJson` is supplied. Each processor
runs as `java -cp <jar + classpath> <Main-Class from the jar manifest> <args>`
with `[maven]` coordinates resolved under `librariesDir`, `{KEY}` data values
resolved for the side (`[maven]`, `'literal'`, `/data/...` extracted from the
installer jar, or plain text) and declared `outputs` SHA1-verified. Response:
`{"ran":n,"skipped":n,"verified":n,"log":["..."]}`. Events:
`installer_processor_start`, `installer_processor_log`, `installer_processor_done`
(`data.index`, `data.total`, `data.main`, `data.line`, `data.exitCode`).

## Events envelope

```json
{"type":"download_progress","taskId":"dl-1","data":{...}}
{"type":"game_log","sessionId":"s1","data":{...}}
```

`taskId` and `sessionId` are omitted when not applicable. Parse `type` first,
then the matching `data` shape.

## R8 / ProGuard

Already in `ZalithLauncher/proguard-rules.pro`:

```
-keep class com.movtery.zalithlauncher.core.NativeCore { *; }
-keep interface com.movtery.zalithlauncher.core.NativeCore$CoreCallback { *; }
```

The callback interface rule is what keeps the `onEvent` method name that
`astra_set_callback` looks up with `GetMethodID`.
