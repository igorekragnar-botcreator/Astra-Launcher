# go-core architecture

## Goals

- Move the launch pipeline of the Android launcher from Kotlin to Go without
  touching the Compose UI, the C/C++ graphics bridges or the Java runtime.
- One shared library (`libastra_core.so`, `arm64-v8a`, Android 8.0+/API 26),
  no third-party Go modules, no cgo outside the `jni` package.
- Keep modded versions (Fabric, Forge, NeoForge) a data problem: they are all
  "a version.json that inherits from vanilla", which `internal/manifest`
  already merges.
- Keep the experimental build installable next to the stable one.

## Layering

```
Kotlin (Compose UI, settings, auth)
        │  JNI, JSON strings, callbacks on worker threads
        ▼
jni/            export.go  bridge.go  jni_helpers.c   (package main, c-shared)
        ▼
core/           Dirs, Resolve, PlanFor, PlanAssets, Download, ExtractNatives, BuildLaunch
        ▼
internal/manifest   version manifest, version.json, rules, inheritance, maven coords
internal/download   worker pool (≤16), SHA1/size verification, .part staging, mirrors
internal/launch     memory planner, G1GC profiles, placeholder expansion, command builder
internal/game       process session, line ring, crash classifier, report writer
internal/javaruntime release-file parser, runtime store/select, Mojang runtime index
```

Dependencies only point downwards; `internal/*` never imports `core` or `jni`,
so the packages can be unit-tested on the host and reused by a future desktop
CLI or a Rust/Go sidecar.

## Launch pipeline

1. **Resolve** — `nativeResolve` parses the version json (Fabric profile /
   Forge / NeoForge / vanilla) and the vanilla parent, and returns a flattened
   `Resolved`: `mainClass`, `assetIndex`, `client`, merged `libraries`
   (child-first, de-duplicated by `group:artifact[:classifier]`), `jvmArgs` and
   `gameArgs` (base-first, then loader tweaks), `javaVersion`, `jarId` (the
   vanilla id that owns the client jar).
2. **Select Java** — `nativeSelectJava` reads `javaVersion.component` /
   `majorVersion` from the resolved version and picks a runtime from
   `<filesDir>/runtimes`. Runtimes are described by their `release` file
   (no process spawn); `java -version` is only a fallback.
3. **Plan** — `nativePlanDownload` builds the task list: client jar, allowed
   library artifacts, natives classifiers, asset index json, log4j config and
   (when the asset index json is already on disk) every asset object.
   Library rules are evaluated against `Env{OS:"linux", Arch:"arm64"}`.
4. **Download** — `nativeDownload` runs a pool of up to 16 workers. Existing
   files that match size + SHA1 are skipped; downloads go to `<file>.part`,
   are hashed while streaming and renamed only on success; failures retry with
   backoff and fall back to the optional mirror URL. Natives jars are unpacked
   into `versions/<id>/natives-<arch>` afterwards.
5. **Build command** — `nativeBuildLaunch` assembles `-Xms/-Xmx` from the
   memory planner, the G1GC profile flags, the manifest's conditional JVM args
   (expanded with `${natives_directory}`, `${classpath}`, `${launcher_name}`, …),
   the classpath, the main class and the game args (modern `arguments.game`
   with rules/features, or legacy `minecraftArguments`).
6. **Run** — `nativeStartGame` spawns java, streams stdout/stderr line by line
   into a ring buffer (default 4000 lines), an optional log file and
   `game_log` events.
7. **Diagnose** — on a non-zero exit `internal/game` classifies the output
   (`out_of_memory`, `native_crash`, `graphics`, `java_exception`, `killed`,
   `unknown`), extracts the Minecraft crash report from the ring and writes a
   JSON + full log pair into `crash-reports/`. The `game_crash` event carries
   the same `Diagnostic`.

## Memory and GC

- `launch.AutoMemory(deviceRAMMB)`: reserve 1.5 GB for Android + launcher
  (half of RAM on ≤2 GB devices), give 55 % of the rest to the Java heap,
  round down to 64 MB, clamp 512 MB..4096 MB, `-Xms` = half of `-Xmx`.
  A 4 GB phone gets 704/1408 MB, 8 GB gets 1792/3648 MB, 12 GB+ is capped at
  2048/4096 MB. Manual mode is validated but not clamped by device RAM.
- `balanced` is Aikar's G1 flags adapted for phones: `AlwaysPreTouch` is left
  out because touching the whole heap at startup costs seconds on mobile
  storage; `aggressive` adds it back with 16 MB regions; `low_latency` lowers
  `MaxGCPauseMillis` to 50; `minimal` is four flags for low-end devices.
- The Go side of the launcher process keeps its own heap small
  (`debug.SetGCPercent(50)`, `debug.SetMemoryLimit(96 << 20)`) because the
  memory budget belongs to the game process.

## Side-by-side experimental build

JNI symbols depend on the Kotlin **namespace** (`com.movtery.zalithlauncher`),
not on `applicationId`, so nothing in `go-core` changes when the app id does.
The repo already ships `debug` with `applicationIdSuffix = ".debug"`. For a
release-like experimental build add a build type or product flavor, e.g.:

```kotlin
create("experimental") {
    initWith(getByName("release"))
    applicationIdSuffix = ".experimental"
    versionNameSuffix = "-experimental"
    matchingFallbacks += listOf("release")
}
```

Because Android gives every applicationId its own data directory, the
experimental build has its own `files/minecraft` and `files/runtimes` unless
you point both at a shared directory. The Go core only ever receives absolute
paths (`root`, `runtimesDir`, `dir`), so sharing or isolating is a Kotlin
decision.

## Extending to mod loaders

Already supported by the data model:

- **Fabric / Quilt** — the profile json is `versionJson` with
  `inheritsFrom` and libraries that only have `name` + `url`
  (`https://maven.fabricmc.net/`); `Library.Artifact()` synthesises the maven
  path and URL. No extra code needed.
- **Forge / NeoForge (1.17+)** — their version json is also an
  `inheritsFrom` document with `arguments.jvm` entries such as
  `-DignoreList=...`, `-DlibraryDirectory=${library_directory}` and
  `--add-modules`/`-p ${library_directory}/...`; placeholder expansion already
  covers `${library_directory}` and `${classpath_separator}`.

Still missing for full Forge/NeoForge support (next steps, kept out of this
first drop on purpose):

1. **Post-download processors** — Forge/NeoForge ship a `processors` array
   (jarsplitter, installertools, srg2sp, binarypatcher…) that must run after
   libraries are downloaded, using the selected Java runtime. Planned shape:

   ```go
   // internal/installer
   type Processor struct{ Jar, MainClass string; Args []string; Outputs map[string]string }
   func RunProcessors(ctx context.Context, java string, libsDir string, list []Processor) error
   ```

   with `${[libraries]...}` / `[maven]` argument interpolation and output
   SHA1 checks. `launch.Build` then needs the resulting extra jars on the
   classpath (they are already declared as libraries in the loader json).
2. **Module path** — Forge's `-p`/`--add-modules` arguments reference
   `${library_directory}` and work once processors produced the module jars.
3. **NeoForge's `install_profile.json`** — only needed by the processor step.

Design rule: loaders stay data + a small `installer` package; the launch path
(`manifest.Resolve` → `launch.Build`) does not grow loader-specific branches.

## Extending to Modrinth (and CurseForge)

Mod management is orthogonal to launching and should be a separate module that
reuses `internal/download`:

```go
// internal/mods (planned)
type File struct{ Path, URL, SHA1 string; Size int64; ProjectID, VersionID string }
type Resolver interface {
    Resolve(ctx context.Context, loader string, gameVersion string, hashes []string) ([]File, error)
}
```

- Modrinth API v2: `POST /v2/version_files` accepts SHA1 hashes (the same hash
  the downloader verifies), `GET /v2/project/{id}/version?loaders=[...]&game_versions=[...]`
  resolves dependencies; `GET /v2/version/{id}` returns `files[].hashes.sha1`
  and `files[].url`.
- CurseForge: the launcher already has an API key and a client; keep the HTTP
  calls in Kotlin or add a `curseforge` resolver with the same `Resolver`
  interface.
- The result is just a list of `download.Task`s into `<root>/mods` (or
  `<root>/versions/<id>/mods` for isolated instances), so integrity checking,
  retries and progress come for free.
- Modrinth `.mrpack` modpacks are `modrinth.index.json` + overrides — a
  resolver that maps `files[]` to tasks and unzips `overrides/` into the
  version directory.

## Migration strategy (strangler pattern)

1. **Shadow phase** — ship `libastra_core.so` behind a setting, call
   `nativeResolve` + `nativeBuildLaunch` for the selected version and log the
   Go command next to the existing Kotlin one (both redacted). Compare
   classpath, heap flags and argument lists; fix diffs before switching.
2. **Downloads** — move library/asset downloads to `nativePlanDownload` +
   `nativeDownload` first: it is the most isolated and self-verifying step.
3. **Launch command** — switch `BuildLaunch` once the shadow diff is empty;
   keep the Kotlin builder behind the flag for one release.
4. **Process + diagnostics** — replace the Kotlin log reader with
   `nativeStartGame`; route `game_crash` into the existing crash screen.
5. **Java runtime** — replace runtime detection/selection with
   `nativeDetectJava` / `nativeSelectJava`.
6. **Cleanup** — delete the Kotlin implementations that are no longer reachable.

Each step is independently shippable and reversible through the same flag.

## Testing

- `go test ./...` covers: rules/features evaluation, maven coordinates,
  vanilla+Fabric inheritance and library overrides, manifest lookup, the
  downloader against `httptest` (parallel, skip, corrupt file, SHA1 mismatch,
  mirror fallback, unsafe paths, cancellation), auto/manual memory, GC
  profiles, the full command builder (classpath, placeholders, legacy args,
  token redaction), runtime selection, ring buffer, crash classification,
  report writing, a real child process session (clean exit, OOM, crash with
  report, kill), asset planning, natives extraction (zip-slip, excludes) and
  the JSON round trip through `core.LaunchRequest`.
- The JNI package is compiled and inspected by the Android build: exported
  symbols and `LOAD` alignment `0x4000` are checked with `llvm-nm` /
  `llvm-readelf` (see `docs/JNI.md`). Device-side smoke test: call
  `nativeVersion()` from a debug screen and watch `adb logcat` for
  `UnsatisfiedLinkError` or ART `JNI DETECTED ERROR` lines.
