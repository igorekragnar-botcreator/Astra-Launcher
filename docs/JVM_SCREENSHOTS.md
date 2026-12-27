# Current Compose screens on the JVM

This harness renders the **production** `LauncherScreen`, `DownloadScreen`,
`VersionSettingsScreen` and `SettingsScreen` composables with Robolectric 4.18.1
native Android graphics. It needs no phone, emulator, KVM or application secrets.
Dependencies are `testImplementation` only. Production UI and GPL attributions
are untouched.

## Regenerate

Prerequisites are the project's normal Android build requirements: JDK 21,
Android SDK (compile SDK 37.2, licenses accepted), network access for the first
Gradle/Robolectric dependency download, and initialized Git submodules.
On the prepared worker these are installed under `/opt`.

From the repository root:

```sh
export JAVA_HOME=/opt/jdk21
export ANDROID_HOME=/opt/android-sdk
export PATH="$JAVA_HOME/bin:$PATH"
bash gradlew --no-daemon --max-workers=1 \
  '-Dorg.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=768m -Dfile.encoding=UTF-8' \
  -Pkotlin.compiler.execution.strategy=in-process \
  :ZalithLauncher:testDebugUnitTest --rerun \
  --tests 'com.movtery.zalithlauncher.screenshots.CurrentScreenshotsTest'
```

`--rerun` reruns this test task even if Gradle has cached its previous result.
The PNGs are written to
`ZalithLauncher/build/screenshots/current/`:

| File | State |
| --- | --- |
| `home.png` | Horizon: three representative installed versions, no account |
| `home-empty.png` | Horizon: no accounts or installed versions |
| `home-en.png` | Same installed fixture, English UI; user version names stay unchanged |
| `home-empty-en.png` | Same empty fixture, English UI |
| `home-cards-en.png` | English installed fixture before testing Cards → Horizon return |
| `download.png` | Versions tab, deterministic five-release fixture |
| `version-settings.png` | Version settings / Overview for fixture 1.21.4 |
| `settings.png` | Settings / Renderer, built-in renderer and driver registries |

JUnit XML and HTML reports are under `ZalithLauncher/build/test-results/` and
`ZalithLauncher/build/reports/tests/`.

## What is real, and what is a fixture

- Russian locale by default; the English home methods override it with `en-rUS`.
  Dark app theme, landscape **960 × 432 dp**, xxhdpi:
  PNGs are **2880 × 1296 px**. Robolectric Android API 35 is pinned independently
  of the app's compile SDK. Animations advance by 3000 virtual milliseconds.
- The actual app theme, layouts, text resources, icons, nested navigation and
  Compose rendering are used. This is not a web recreation or hand-drawn mockup.
- The harness starts a plain `ComponentActivity`, not `MainActivity` or the
  native-initializing `ZLApplication`. It supplies global context and app paths,
  and initializes the production renderer/driver registries. It renders screen
  contents, **not** Android system bars or the outer main-activity navigation.
- MMKV's one-argument factory and string read are shadowed with an empty
  read-only store. The favorites repository is marked loaded and empty through
  its state delegate. Native MMKV, the Rust game engine, GPU drivers and game
  processes are not loaded or exercised.
- The download repository receives a fixed manifest before composition. IDs
  are representative 1.21 releases; all dates intentionally use the same fixture
  timestamp. URLs use `example.invalid`. No live catalog, downloads or account
  requests are needed.
- The version-settings fixture has a real temporary version directory and
  `VersionInfo`, not a usable Minecraft installation.

These are visual baselines, not end-to-end phone tests. They do not establish
that Minecraft launches, backups restore, crash recovery works, touch/keyboard
input is correct, or every settings tab fits. Existing clipping/truncation is
preserved, not corrected by this tooling.

The baseline tree includes the three 1.6 feature PRs (`c4182a8`). The four
requested captures do **not** show the per-world backup menu or crash-cause
activity; those still need dedicated states/fixtures (and real-device flow
checks). The redesign must retain those features and all original credits.


## Horizon checkpoint

The Horizon home captures include the actual new `LauncherScreen` and shared
`HorizonBottomBar`, composed with inert callbacks (no launches). They do not start
the entire `MainScreen` activity/navigation graph. Installed versions use
temporary fixture directories and test-only repository state injection.
The production shell calls the same components with real navigation/event
callbacks. Both images are visual checks, not device-flow validation.

## Home localization regression checks

The installed and empty home fixtures assert the account fallback, action row,
all four navigation labels, Files, Tasks and Play in both Russian and English.
They also assert that Play is disabled without installed versions and enabled
with the fixture versions. The English cards test clicks the production
Cards and servers control and returns through the translated Horizon control.
It does not verify any external navigation destination or launch a game.

To run just these checks and their real Compose captures, use the command above
with `--tests '*CurrentScreenshotsTest.home*'`.

Horizon copy is currently translated into Russian with English as the default
fallback for all other locales. Only the new Horizon keys intentionally suppress
MissingTranslation, following the existing crash-help resource policy; no
project-wide lint check is disabled.

## Seeded landscape checkpoint

Home and the visible neighbor slices render the production `PixelScene`.
The scene seed is the stable version-folder path hash (not its display index or
locale); no-version home uses snow. Five original palettes are available.
Screenshot home fixtures use a fixed `astra-horizon-jvm-fixture` directory under
the JVM temporary directory so scene seeds do not depend on a Robolectric sandbox
directory. The user-provided version names deliberately remain Russian in English.

Rasters are generated on `Dispatchers.Default` at 240 × 120 pixels and scaled
with nearest-neighbor sampling; resizing/cropping does not regenerate each frame.
The access-order cache holds at most six rasters: **675 KiB of pixel data**,
plus managed/native image overhead and any still-composed/in-flight images.
Eviction drops references rather than recycling bitmaps still used by Compose.
The capture waits until all three installed-fixture scenes (or one empty-fixture
scene) are ready, rather than photographing async placeholders.

Pure JVM tests cover seed determinism, palette/opacity, different folder art,
reuse, LRU eviction and a 30-change bounded-cache loop. This is **not** a memory,
GPU or frame-time measurement on a 3 GB phone. No animation was implemented in
that initial checkpoint; the later 1.7 checkpoint adds crossfade and reduced-motion support; animation settings/accessibility and real-device stress checks
are still required before completing handoff step 2.


## 1.7 production Horizon captures

The current harness also covers 640×360, 800×360 (font scale 1.3) and
1000×450 landscape home layouts, localized settings search and its empty result,
the production catalogue preview pane, and stepped switch/slider/button semantics.
New files include `home-640.png`, `home-800-font130.png`, `home-1000.png`,
`catalogue-preview.png`, `settings-search.png` and `stepped-controls.png`.

The preview fixture supplies only metadata. Both its title and install action
return that same project to the production navigation callback; they do not bypass
the project/version/dependency chooser. The control test checks native toggle
semantics, a disabled button, and a 24/100 slider value despite 20 visual cells.
The order tests cover row/column mapping, missing and duplicate records, bounded
keyboard reorder and preservation of the old snapshot.

These captures are not a full phone-flow recording. They do not verify real
cutouts/system bars, TalkBack speech or hardware gamepad focus, renderer/GPU
performance, account login, multiplayer sessions, downloads or Minecraft startup.
Legacy cards/servers remain available from the home action rather than losing
their binding/settings/ping features. Full accordion server migration, drag reorder
and shared-bounds scene transitions remain follow-up design work.


## Integrated 1.7 staging validation

The full launcher JVM suite was rerun after merging main `0e5fd37`, the Horizon
UI, Worlds/Crash and reliability changes: **201 tests, zero failures, errors or
skips** (`:ZalithLauncher:testDebugUnitTest --rerun`). This includes 14 current
screen checks, 9 Worlds/Crash checks and the logic-level backup retry, control
conversion, log sanitization and renderer selection tests.

Run `--tests '*HorizonWorldsCrashTest*'` to regenerate the additional production
Compose captures under `ZalithLauncher/build/screenshots/worlds-crash/`:
`worlds-split.png`, `worlds-compact.png`, `copy-timeline.png`,
`crash-recovery.png`, `crash-share.png`, and `crash-compact-en.png`.
The copy checks prove selection alone does not restore, the explicit restore
callback receives the selected archive, and an open game disables restore.
The crash checks prove primary actions remain visible with long advice.
These are callback/semantics checks, not actual archive restoration or a native
Minecraft crash/relaunch.

Lint comparison against main: **1491 → 1486 errors**, **178 → 187 warnings**,
4 hints unchanged. All five prior non-translation/non-vendored-permission error
categories were fixed. Remaining errors are 1435 MissingTranslation and 51
MissingPermission findings in vendored SDL Bluetooth code. The nine additional
warnings are now-unused legacy resource strings; Gradle transform cache hashes
were normalized when comparing native-alignment warning identities.
Lint still exits nonzero; no global suppression or baseline was introduced.

Release builds use JDK 21, `-Darch=arm64` / `-Darch=x86_64`,
`:ZalithLauncher:assembleRelease` and a **temporary, untracked** Gradle init
script setting release `signingConfig = null` in `androidComponents.finalizeDsl`.
Both version 1.7 / 10700 single-ABI APKs were built successfully. They are
unsigned staging artifacts, not installable release packages: `apksigner verify`
rejects them for missing signature metadata. No key, password, public release
or latest-version feed change is part of this work.
