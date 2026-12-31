# go-core

Go implementation of the Astra Launcher launch core. It is a self-contained Go
module that compiles to a single `libastra_core.so` for Android (`arm64-v8a`)
and is called from Kotlin over JNI.

The Kotlin UI, the Java runtime, the C/C++ graphics bridges and the Rust engine
stay where they are; `go-core` owns the launch pipeline:

| Area | Package |
|---|---|
| `version_manifest_v2.json`, `version.json`, inheritance (Fabric/Forge/NeoForge), rules | `internal/manifest` |
| Parallel download (up to 16 workers), ranged chunking, `.part`/`.part.json` resume, adaptive throttling, SHA1 verification, mirror fallback | `internal/download` |
| Classpath, JVM/game arguments, placeholders, access-token redaction | `internal/launch` |
| Automatic heap sizing and G1GC profiles (authoritative for real Android launches) | `internal/launch` (`memory.go`, `g1gc.go`) |
| Game process, log streaming, crash classification, credential-redacted ZIP diagnostic bundle | `internal/game` |
| Forge/NeoForge install processors (Maven/data resolution, `Main-Class`, SHA1 outputs, dry-run planning) | `internal/installer` |
| Java runtime detection, selection and Mojang runtime index | `internal/javaruntime` |
| Facade + JSON contracts | `core` |
| JNI exports and C helpers | `jni` |

Design notes and the roadmap (loaders, Modrinth, migration phases) live in
[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md). The exact JSON contracts are in
[`docs/JNI.md`](docs/JNI.md).

## Requirements

- Go 1.24+ (tested with 1.27.5), `CGO_ENABLED=1` for the JNI package
- Android NDK (tested with 25.2.9519653) for the `.so`
- No third-party Go modules: the core only uses the standard library

## Quick start

```bash
cd go-core
go test ./...                     # unit + integration tests on the host
go vet ./...

# Android arm64-v8a (API 26 = Android 8.0)
./scripts/build-android.sh        # Linux/macOS
.\scripts\build-android.ps1       # Windows PowerShell
# -> dist/arm64-v8a/libastra_core.so
```

The build script picks the newest NDK under `$ANDROID_HOME/ndk` (or
`ANDROID_NDK_HOME`), sets `GOOS=android GOARCH=arm64 CC=<ndk>/.../aarch64-linux-android26-clang`
and builds with:

```
go build -buildmode=c-shared -trimpath -buildvcs=false \
  -ldflags "-s -w -extldflags=-Wl,-z,max-page-size=16384" -o dist/arm64-v8a/libastra_core.so ./jni
```

`-Wl,-z,max-page-size=16384` is required for 16 KB page devices (Android 15+
arm64). The resulting library is ELF64 AArch64 and only depends on `libc`,
`libdl` and `liblog`.

## Integrating into the app

The Kotlin side is already in the repo:
`ZalithLauncher/src/main/java/com/movtery/zalithlauncher/core/NativeCore.kt`
(package `com.movtery.zalithlauncher.core`, which the JNI symbol names depend on).

Wire the prebuilt library into Gradle (`ZalithLauncher/build.gradle.kts`):

```kotlin
val goCoreDir = rootProject.file("go-core")
val goCoreJniLibs = layout.buildDirectory.dir("go-core/jniLibs")

val buildGoCore by tasks.registering(Exec::class) {
    group = "go-core"
    workingDir = goCoreDir
    environment("OUT_DIR", goCoreJniLibs.get().asFile.absolutePath)
    commandLine("bash", "scripts/build-android.sh") // or powershell + build-android.ps1 on Windows
    inputs.dir(file("$goCoreDir/core"))
    inputs.dir(file("$goCoreDir/internal"))
    inputs.dir(file("$goCoreDir/jni"))
    outputs.file(goCoreJniLibs.map { it.file("arm64-v8a/libastra_core.so") })
}

androidComponents {
    onVariants { variant ->
        variant.sources.jniLibs?.addStaticSourceDirectory(goCoreJniLibs.get().asFile.absolutePath)
    }
}

tasks.matching { it.name.startsWith("merge") && it.name.contains("JniLibFolders") }
    .configureEach { dependsOn(buildGoCore) }
```

`proguard-rules.pro` already keeps `NativeCore` and its `CoreCallback`.

## Calling it from Kotlin

```kotlin
if (NativeCore.isAvailable) {
    // 1. once, early
    val info = NativeCore.nativeInit(filesDir.absolutePath) { eventJson ->
        // parse on a worker thread, e.g. download_progress / game_log / game_crash
    }

    // 2. resolve version json (+ parent json for Fabric/Forge/NeoForge)
    val resolved = NativeCore.nativeResolve("""{"versionJson": $versionJson, "parentJson": $parentJson}""")

    // 3. plan + download (16 workers, SHA1 verified, natives extracted)
    val plan = NativeCore.nativePlanDownload("""{"resolved": $resolved, "root": "$mcRoot", "mirror": true}""")
    val dl = NativeCore.nativeDownload("dl-1", """{"dir": "$mcRoot", "tasks": ${plan.tasks()}, "natives": ${plan.natives()}, "nativesDir": "$nativesDir", "workers": 16}""")

    // 4. pick Java (see nativeSelectJava) and build the command line
    val cmd = NativeCore.nativeBuildLaunch("""
        {"resolved": $resolved, "root": "$mcRoot", "javaPath": "$javaPath",
         "account": {"username": "$name", "uuid": "$uuid", "accessToken": "$token", "userType": "msa"},
         "memory": {"mode": "auto", "deviceRamMb": 8192}, "gcProfile": "balanced",
         "launcherName": "Astra", "launcherVersion": "1.7.6"}
    """)

    // 5. start and supervise the game
    val session = NativeCore.nativeStartGame("""
        {"sessionId": "s1", "command": $cmd, "dir": "$versionDir",
         "logFile": "$mcRoot/logs/latest.log", "crashDir": "$mcRoot/crash-reports"}
    """)
}
```

(The snippet interpolates JSON for readability; in the app build the request
objects with the project's serializer.)

## Behaviour worth knowing

- **Auto memory** (`memory.mode = "auto"`): reserves 1.5 GB for Android + the
  launcher, gives the Java heap 55 % of the rest, rounds down to 64 MB, clamps
  to 512 MB..4096 MB and sets `-Xms` to half of `-Xmx`. The chosen values and
  the reasoning are returned in `memory.reason`.
- **G1GC profiles**: `balanced` (Aikar flags adapted for phones, no
  `AlwaysPreTouch`), `aggressive` (adds `AlwaysPreTouch`, 16 MB regions),
  `low_latency` (50 ms pause goal), `minimal` (4 flags for low-end devices).
- **Downloads** skip files that already match size + SHA1, stream into
  `<name>.part`, verify SHA1 and rename only after the check. Files >= 4 MiB
  with server `Accept-Ranges` use parallel 1 MiB chunks with persistent
  `<file>.part.json` resume, EWMA-based adaptive concurrency (2–6 workers) and
  an optional token-bucket bandwidth cap; smaller interrupted files resume via
  single-stream `Range`. Official URLs are always tried first; with
  `mirror: true` a BMCLAPI URL is appended as a fallback for known hosts.
- **Launch command** honours manifest `rules` (`os`, `arch`, `features` such as
  `has_custom_resolution` / `is_demo_user`), expands `${...}` placeholders and
  returns `redactedArgs` with the access token masked — log only those.
- **Crash diagnostics** classify `out_of_memory`, `native_crash`, `graphics`,
  `java_exception`, `killed` and `unknown`, extract the Minecraft crash report
  from the log ring and write `crash-reports/astra-<session>-<time>.json` + `.log`.
- **Java runtimes** are read from the `release` file (no process spawn) with a
  `java -version` fallback; `Select` prefers an exact major match, then the
  smallest newer runtime, and filters by architecture.

## Not implemented yet

Tracked in `docs/ARCHITECTURE.md`: quick-play arguments and Microsoft
device-code auth (stays in Kotlin), plus replacing `VMLauncher.launchJVM`
with an out-of-process game session (Android relies on in-process JVM hooks).

Implemented and covered by tests: Forge/NeoForge install processors
(`internal/installer`, `nativeRunProcessors`, including `dryRun` planning for
the Forge/NeoForge `.jar` install UI), the log4j `${path}` argument
(`launch.Build`), legacy `virtual`/`map_to_resources` assets
(`MaterializeLegacyAssets`) and credential-redacted ZIP diagnostic bundles
(`game.WriteBundle`, `nativeExportBundle`).
