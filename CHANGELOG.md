# Changelog

All notable changes to this fork are recorded here. Upstream history lives in
the git lineage of the fork point.

## Astra 1.7 (staging)

- Horizon interface: generated version scenes, adaptive bottom navigation and mini
  Play, word tabs, a version hub, stepped surfaces, switches and cell sliders.
- Localized settings search opens the owning section; catalogue project previews
  keep the existing compatible-version, dependency and installation-folder flow.
- Home version ordering migrates old grid order without deleting the old layout;
  move actions work without dragging. Legacy cards and servers remain reachable.
- Task strip and task sheet, safe control insets, keyboard/gamepad Start-to-Play,
  an additive Astra transition option and reduced-motion intensity support.
- Guard older Android pen APIs and USB receiver registration, correct SDL surface
  format, load file-manager settings off the UI thread, and use configuration-aware
  localized text in the server refresh callback.
- Worlds use an adaptive list/detail layout and an explicit select-then-restore
  copy timeline. Failed pre-launch backups offer Retry, launch without a copy,
  or Cancel; crash recovery actions stay outside scrolling advice.
- Import/export a supported subset of FCL v21 and ZL2 keyboard control layouts,
  rejecting unsupported behavior instead of silently dropping it.
- Sanitize common tokens, credentials and private paths before log HTTP uploads;
  local logs stay unchanged. Filtering is best-effort: review before sharing.
- Renderer fallback handles missing/empty registries and revalidates declared
  Minecraft compatibility at launch, before native loading.
- Includes all Astra 1.6 reliability fixes. This staging version is not a public release.

## Astra 1.6

- Log uploads now reject missing, empty, unreadable and oversized files, enforce
  the 2 MiB limit during reading, and show read/upload errors safely.
- Changing or resetting an offline skin keeps the player's UUID (and saved-world
  identity); classic/slim is sent independently as skin metadata.
- Explicit per-version Java choices are checked again before native startup;
  missing, damaged or incompatible runtimes report a reinstall/change-runtime error.
- Android modpack import accepts ZIP/Modrinth MIME types and extension-qualified
  file links instead of all application documents. Generic shared attachments
  with opaque content URIs must be opened through Astra's file picker.
- JVM tests use portable temporary fixtures and the production version tables;
  corrected snapshot-order assertions without changing the version comparator.

- Automatic local world backups before launch, retaining the three latest
  archives per world, with recovery from the world manager.
- Completed the Russian translation of the main interface strings.
- Plain-language crash explanations and a guarded, one-time memory adjustment
  and retry for explicit Java heap exhaustion; other causes show advice.
- **Signing key changed:** the 1.5.1 signing key was lost. Android cannot install
  1.6 over 1.5.1. Export worlds, settings and other important data before
  uninstalling the old app; uninstalling can remove app data. Then install 1.6
  and restore your backup. Future updates must use the new signing key.
- The Horizon redesign is not included; it is being developed separately for 1.7.

## Astra 1.5.1

Controls:

- New **Controls Opacity** slider in Settings → Controls and in the in-game
  settings menu. It dims the whole on-screen control layout while playing
  (0–100 %, fine tuning by long-press), without hiding it and without touching
  the game itself. The value is stored with the other control settings, so it
  survives restarts and applies to every version.
- The game screen honours the same value while rendering the touch controls, so
  the change is visible immediately, not only after reopening the world.
- Russian strings for the new setting.

Renderers:

- **AstraGL** (experimental) is now part of the app: the launcher's own Mesa build
  (Zink on top of Vulkan, presented through OSMesa) ships for `arm64-v8a`,
  `armeabi-v7a` and `x86_64`. It is offered in the renderer list when the library
  is bundled for the device's ABI, and Kopper Zink stays the default for new
  installs.
- The OSMesa bridge now hands the real `ANativeWindow` to the window-target build,
  so Zink presents through its Kopper swapchain instead of a CPU buffer that never
  reached the screen. The CPU readback path stays for the other OSMesa renderers,
  which keeps Kopper Zink, GL4ES, VirGL and the others untouched.
- Fixed three crashes on the AstraGL path that happened right after
  `glfwMakeContextCurrent`: a 1x1 placeholder buffer used as a Vulkan surface, a
  recursive `flush_front` through `st_context_flush`, and a NULL resource passed
  to `tc_flush_resource` before the first draw.
- Known limitation: on the x86_64 emulator (software Vulkan through SwiftShader)
  AstraGL draws the Mojang splash at 28–45 fps but can stall at the end of
  resource loading, after the last texture atlas. A real Vulkan driver is what
  this path is built for; select Kopper Zink on an emulator.

## Astra 1.5

- New home screen: a permanent navigation rail (Home, Download, Multiplayer,
  Settings, Task Menu, Files), a centred empty state, one version card and a
  full-width Launch action, with quick tabs for Versions, Download and
  Accounts. The old draggable card grid and its guide step are gone.
- New adaptive launcher icon and store icon; the app theme is now
  `AppTheme.Astra`.
- Files is reachable from the rail, so instance files, logs and control
  layouts no longer need a detour through settings.
- Game state moved from `zalith-game.cfg` to `astra-game.cfg`, with a one-time
  migration so existing installations keep their selected version and
  favourites.
- The game process now receives `ASTRA_VERSION_CODE`; `ZALITH_VERSION_CODE`
  stays for mods and scripts that still read it.
- Launcher update checks go straight to the GitHub feed; the Chinese mirror
  fallback was removed.
- About credits MovTery as the original author of ZalithLauncher 2.
- Russian and English strings for the new navigation and home screen.

## Astra 1.0.0

First Astra Launcher release, forked from Basalt 2.0.1:

- Rebranded from Basalt to Astra Launcher: new application id
  `dev.astra.launcher`, app label, versioning and project links.
- New Astra design system: deep indigo/navy surfaces, aurora violet and cyan
  accents, a new `ASTRA` palette as the default theme, rounded expressive
  shapes, and a new adaptive launcher icon plus splash mark.
- New `AstraBackdrop` starfield/aurora canvas on the home and splash screens,
  used whenever no custom background is set.
- Typography refreshed: Sora for display, headline and title roles, with Geist
  retained for body and labels, and Geist Mono for code.
- Updated English, Russian and Brazilian Portuguese strings for the new name.

## Unreleased

Project and site work published after the 2.0.0 tag:

- Crash-loop autopilot. A failed launch is classified from its own log and, when
  the fix is safe, applied and retried once: the player is told what changed.
  New engine modules `diagnose` (classification, pure over log lines) and
  `supervisor` (the bounded retry loop). Covered: heap exhaustion, renderer
  init failure, unresolved mod sets, mixin failures, unsupported Java,
  corrupt downloads, and JVM argument errors, which are never retried.
  Safety rules: the same fix is never applied twice, the loop stops at three
  launches, a heap fix stays inside 75% of device RAM and under the ceiling,
  a mod is only disabled by a reversible rename and only when the log names a
  file that exists, and anything the host cannot do is reported instead of
  guessed.
- `ChildProcessExec` now drains stderr as well as stdout. The JVM prints
  `OutOfMemoryError`, `UnsupportedClassVersionError` and bad-flag errors on
  stderr, so crash diagnosis was blind to exactly the lines it needs. Two
  reader threads feed one channel, so neither pipe can deadlock the other.
- CLI `basalt play` supervises by default; `--supervise false` turns it off.
  The GUI passes the same flag through.
- Fixed a regression from the 2.0.1 launch-plan fix: the CLI passed
  `substituteClasspath: false`, leaving `${classpath}` unsubstituted, so
  `basalt play` died with `ClassNotFoundException: net.minecraft.client.main.Main`.
- Android: `CrashTriage` classifies a launch through the same Rust rules over
  JNI, returning a typed fix (heap, renderer, Java major, refetch, disable
  mods) the launch-failure UI can act on.

- CurseForge 403 fix: `api.curseforge.com` rejects every request that carries
  no `x-api-key`, and this build ships no key, so mods, shader packs, resource
  packs and modpacks all failed with `Forbidden: API Key missing or invalid`.
  `mirroredCurseForgeSource()` now leads with the keyless MCIM mirror when no
  key is configured and keeps the official source in front when one is.
  Modrinth was never affected.

- Published at `github.com/loak7993-code/basalt` (public, GPL-3). Build
  output, `node_modules`, the served site bundle, the release keystore and the
  share log are no longer tracked, and the release keystore passwords were
  removed from `gradle.properties`. History was rewritten to purge those paths,
  which took the repository from 1.8 GB to 443 MB. The shipped binaries are
  release assets, not commits.
- Tag `v2.0.0` carries the arm64 APK, the universal APK and the AppImage, with
  release notes and the verification record.
- Linux CLI build fix: `EngineOptions` gained `ignore_default_user_jvm`,
  `strings_only` and `substitute_classpath` for the Android launch-plan work
  and `cli/src/launch.rs` was never updated, so `cargo build` in `cli/` failed
  with E0063. Desktop now sets all three to false, which is the behaviour the
  shipped binary already had.
- Dead code removed: the CLI's unused `download_with_retry` helper and its
  `RETRY_ATTEMPTS` constant (superseded by the inline URL rotation in
  `run_all`), plus unused imports in the engine.
- Engine and CLI are now `cargo fmt` clean and `cargo clippy -D warnings`
  clean. GitHub Actions runs both test suites, both lint gates and the site
  build on every push.
- Site: benchmark section with the measured install times (Android 120s Kotlin
  engine vs 37s Rust engine, Linux 30s vs 13s), a screenshot lightbox, a
  copyable one-line Linux install command, the AppImage sha256 next to the
  download, OG card, favicon, skip link and visible focus rings.
- Site fix: the hero's flex child had `min-width: auto`, so the headline
  overflowed its column and the section's `overflow-hidden` clipped it on
  mobile. Fixed with `min-w-0` and a responsive type scale.

## 2.0.0 - 2026-10-09

Update (2026-10-10): the Android download engine now runs in Rust too. The
`basalt_engine` download module (shared keep-alive agent, bounded workers,
60s timeouts, 3-attempt retries with URL rotation, SHA1 verification,
byte-accurate progress) is bound over JNI with a job-based API
(start/progress/wait) and replaces the Kotlin `BatchDownloader` transfer path
for version installs, with the Kotlin engine kept as fallback. Measured on
the emulator with fresh 26.3 installs back to back: Kotlin engine 120s, Rust
engine 37s — 3.2x faster. Verified: no fallback warnings during the Rust-path
launch, install completes with zero failures.

- The launch engine is now Rust (`engine-rs`, crate `basalt_engine`): version
  manifest parsing, Mojang library rule evaluation, classpath construction,
  memory and GC policies, argument assembly, and an exec strategy interface,
  all as first-party Rust with serde models.
- The full Kotlin engine test suite is ported and green (`cargo test`, 14
  tests), including a parity test proving the Rust plan matches the args the
  app actually launched with on-device (heap 1637M, tuned G1 baseline,
  ActiveProcessorCount=4).
- The Android app binds to the Rust engine over JNI
  (`libbasalt_engine.so`, x86_64 + arm64, NDK 27, minSdk 26): the GC policy
  and the device-proportional memory default now run through
  `libbasalt_engine.so` in both the main and `:game` processes.
- If the native library ever fails to load, every call degrades to the
  identical Kotlin policy and logs the failure once, so a broken build cannot
  change launch behavior.
- Verified on the emulator: fresh launch through the `:game` process with zero
  fallback warnings and identical args through the Rust path.
- The Kotlin `:engine` module remains as the reference implementation and its
  tests still run in Gradle builds.

## 1.2.0 - 2026-10-09

- New `:engine` module, Basalt's own launch engine: version manifest parsing
  (real 26.3 shape), Mojang library rule evaluation (os/arch/features),
  classpath construction, memory and GC policies, full JVM and game argument
  assembly with placeholder substitution, quick play handling, and an exec
  strategy interface with a reference child-process implementation.
- 23 unit tests run against the real Mojang 26.3 manifest as the fixture:
  platform filtering, natives selection, policy overrides, placeholder
  resolution, command formation, real exit codes.
- The app's launcher now applies its GC policy through the engine's
  `gcPolicyFromArgs` + `applyTo`, so the tested engine logic is the single
  source of truth for launch behavior instead of an inline copy.
- 26.3 detail: the manifest now ships its own JVM defaults
  (`default-user-jvm`: heap, ZGC on desktop, CompactObjectHeaders,
  AlwaysPreTouch). The engine evaluates them, then the caller's policy
  replaces heap and collector selection; object-layout flags survive.

## 1.1.0 - 2026-10-09

- Empty home now carries its own action: when no versions are installed, the
  card grid area shows a compact empty state with a working "Download a
  version" button that opens the download screen.
- Version names on home cards and in the version row render in Geist Mono,
  matching the download list.
- Verified the game console persists to disk per version (`versions/<name>/
  Basalt/`); the JVM args section is now inspectable after a crash instead of
  living only in the on-screen log view.

## 1.0.0 - 2026-10-09

Fork of ZalithLauncher2, upstream 2.6.1 (commit d93722e).

- Rebrand to Basalt: new application id `dev.leonxlnx.basalt`, new name, icon,
  release keystore (`basalt.jks`, committed for side-load distribution,
  password documented in the README).
- Locked dark look: new Basalt palette (near-black canvas `#050505`-`#0A0A0A`,
  panel ramp `#101012`-`#17181A`, single emerald accent), set as the default
  color theme; dark mode on by default.
- Typography: Geist Sans for UI text, Geist Mono for numeric and code surfaces,
  both bundled (OFL). Icon family swapped wholesale to Phosphor bold (MIT).
- Offline accounts are now the first entry in the login menu.
- Memory allocation defaults now scale with the device (about 55% of total RAM,
  floor 1536 MB within device limits) instead of the upstream tier table that
  capped every 6 GB+ device at 2048 MB.
- The game JVM gets a tuned G1 baseline when the user has not configured a
  garbage collector (`-XX:+UseG1GC`, `G1NewSizePercent=20`,
  `G1ReservePercent=20`, `MaxGCPauseMillis=40`, `G1HeapRegionSize=16M`,
  `-XX:+DisableExplicitGC`).
- Update and project info endpoints repointed to the fork's repository; the
  upstream donation and translation-service links removed from the fork.
- Festival effects (seasonal overlays) disabled by default.
