# Astra Launcher

A Minecraft: Java Edition launcher for Android with a cosmic, astral interface:
deep-space surfaces, aurora violet and cyan accents, Sora display type and a
starfield backdrop. Offline accounts come first, modern versions are supported,
and the performance defaults stay honest on phone-class hardware.

Astra Launcher is a fork of [Basalt](https://github.com/loak7993-code/basalt),
which itself is a fork of
[ZalithLauncher 2](https://github.com/ZalithLauncher/ZalithLauncher2) (GPL-3.0)
by MovTery and contributors. The runtime core (the Android JVM port, LWJGL
patches, GL renderers, input bridge) is upstream GPL code, credited and
unchanged in lineage. The product layer in this fork is rebranded and
redesigned: a new Astra palette and identity, Sora + Geist typography, a new
launcher and splash mark, rounded expressive shapes, a live starfield
background, and a new application id.

This launcher is not affiliated with, endorsed by, or connected to Mojang
Studios or Microsoft. Java Edition game files are downloaded at runtime from
Mojang's own public endpoints. Playing multiplayer on online-mode servers
requires a legitimate Minecraft account; offline accounts exist for offline
play and offline-mode servers.

Site: **https://igorekragnar-botcreator.github.io/Astra-Launcher/** ·
Downloads: **[Releases](https://github.com/igorekragnar-botcreator/Astra-Launcher/releases)**

## Features

- Java Edition installation and bundled Java 8/17/21/25 runtimes; actual game
  compatibility depends on the selected renderer, GPU and Minecraft version
- Offline accounts first: the login menu opens on offline login; Microsoft and
  authlib-injector accounts still work
- Version install from the official Mojang manifest, with parallel download and
  SHA1 verification
- Built-in **MobileGlues** (OpenGL 4.0, no launcher-side maximum Minecraft version
  cap) and **SimpleFPEWrapper** (OpenGL 2.1 / 3.2+ compatibility) renderers from
  ZalithLauncher 2, with global and per-version configuration
- Optional **LTW** core-profile GL-to-GLES wrapper from MojoLauncher (experimental,
  Minecraft 1.17–26.2 selection range, all four Android ABIs); existing defaults
  and controls are unchanged
- Renderer options (gl4es, ANGLE, Zink, VirGL) from the upstream plugin ecosystem,
  plus **AstraGL** (experimental): the launcher's own Mesa build, Zink over Vulkan
  presented through OSMesa, built for `arm64-v8a`, `armeabi-v7a` and `x86_64`
- Virtual mouse, joystick, gyroscope, gamepad support; control layout editor
- Terracotta multiplayer rooms, mod loader installs (Forge/Fabric/NeoForge/OptiFine/Quilt)
- Astra design system: deep indigo canvas, aurora accents, animated starfield,
  Sora display typography, new adaptive icon and splash mark

## Quick start

Build:

```bash
git clone https://github.com/igorekragnar-botcreator/astra-launcher.git
cd AstraLauncher
./gradlew :ZalithLauncher:assembleDebug
```

The debug APK lands in `ZalithLauncher/build/outputs/apk/debug/`. Install it on
an Android 8.0+ (API 26) device and allow install-from-unknown-sources.

First run on the device:

1. Choose landscape or portrait for the launcher menu. Minecraft itself always stays landscape. Change the menu orientation later in Settings → Launcher.
2. Add an offline account: Accounts, then pick Offline, and type a name.
3. Download: Game, pick a version, install. Bundled Java runtimes and game components are prepared here on first install (and updated here when needed), not at app startup.
4. Home: pick the version card, Launch.

### Renderers and SDL3

LTW is an **opt-in** renderer: Settings → Renderer → **LTW (experimental)**. It is shown only when
its native library is installed. It uses the system GLES driver and keeps its
upstream GL 3.3 default; it does not enable fixed-function Minecraft versions
or certify a GPU/Android combination.

SDL3 is already bundled. This update **does not replace it with MojoSDL** or
update Turnip/Freedreno/Zink. Mojo's current Mesa packages and SDL/input JNI
contracts need a separate native integration; blindly swapping libraries can
break rendering, touch input or the keyboard. In particular, **Adreno 8xx and
Minecraft 26.3 are not newly verified by this change**.

See [the Mojo compatibility review](docs/MOJO_RENDERING.md) for the exact
boundary and device-test checklist, and [LTW provenance and rebuild instructions](third_party/ltw/README.md)
for the pinned upstream artifact, complete corresponding source and LGPL notices.
No release or auto-update metadata is changed by this work.

### What has been verified

The x86_64 build was installed on an Android 16 emulator (Pixel 6 profile,
`-gpu host`, RTX 3050) and the whole flow was run end to end:

- 26.1.1 installed (533 MB, 5201 files) through the Rust engine, offline
  account created, world generated, and the game reached the in-game HUD.
- 26.3 failed to create a graphics backend in that historical emulator run:
  Vulkan reported missing features and the OpenGL path hit a `glGetError`
  mismatch. The cause was not isolated sufficiently to certify newer versions
  or rule out launcher/bridge issues.
- The previously recorded emulator frame rate was 38–49 in menus and 8–12
  in a generated world. Those numbers do not benchmark LTW or predict phone FPS.

These are earlier project observations, not a new device test of this PR.
Neither a Vulkan version number alone nor a recent phone guarantees that a
particular driver/game/mod combination will work.


### World backups

Before each game launch (including Quick Play and multiplayer), Astra checks
every world in that game folder. A world is compressed only when its contents
or directory structure differ from its newest valid ZIP archive. File contents
are checked with SHA-256, not just timestamps or sizes, so deleted files,
same-size edits, restored timestamps and a just-restored world are detected.
An untouched world's older history is not rotated away by unrelated launches.
The checks still read world files and validate the archive, so large worlds
can delay launch even when no new ZIP is necessary.

The newest **three archives per world folder** are kept using fast compression,
outside Minecraft's `saves` list at
`<game directory>/.astra-world-backups/<world folder>/`.
On a backup error, launch stops and shows the reason. Cancel and fix the problem,
or explicitly choose **Launch without backup** for that launch only. The choice
is never saved. Cancellation and the guard against another running game cannot
be bypassed. The existing manual folder-copy action is unchanged.

Open a world's menu in the saves manager, choose **Automatic backups**, then
tap **Restore** beside a date. Close Minecraft first. Astra validates and extracts
the archive separately and ensures there is a copy of the current world before
replacing it. That safety copy counts toward the three retained archives.
Old archives are pruned only after the entire backup batch or restore succeeds.
Failures preserve existing archives and may temporarily leave more than three
copies; cleanup is retried after the next successful backup.
A failed restore leaves the current world in place or preserves it in
`restore-previous` beside the archives; the next launch retries recovery.
If recovery cannot finish, the error includes the preserved folder's path.
Never delete that folder while recovery is pending.

These are local recovery copies, not off-device backups: deleting the game
directory also deletes its archives. History is associated with the world folder
name; renaming or deleting a world does not delete or move its old archives.

**По-русски:** перед каждым запуском проверяются все миры игровой папки,
но новый ZIP создаётся только для изменённого мира. Сравнивается содержимое
файлов (SHA-256) и структура папок с самым новым проверенным архивом,
а не только размер и время изменения. Запуски на сервере или в другом мире
не вытесняют историю нетронутого мира. Проверка всё равно читает данные,
поэтому большой мир может задержать запуск даже без новой копии.
Хранятся три последних архива каждой папки мира.

При ошибке запуск останавливается и показывает причину. Можно отменить,
устранить проблему или явно выбрать **Запустить без копии** только на этот раз.
Разрешение не запоминается; отмену и запрет запуска при работающей игре обойти
нельзя. В меню мира откройте **Автокопии миров** и нажмите **Восстановить**
у нужной даты. Сначала обеспечивается копия текущего мира; она входит в лимит
из трёх. Старые архивы удаляются только после успеха всей операции.
После ошибки их может временно остаться больше трёх — до следующего успешного
копирования. Перед восстановлением закройте Minecraft. Если замена или возврат
папки не удались, текущий мир остаётся в `restore-previous`; путь будет в ошибке,
а следующий запуск повторит восстановление. Не удаляйте эту папку.
Копии находятся в `.astra-world-backups` рядом с `saves`, поэтому удаление
всей игровой папки удалит и их. При переименовании мира старые архивы
остаются под прежним именем. Ручная копия папки работает как раньше.

## Configuration

No build-time configuration is required. Optional properties live in
`ZalithLauncher/gradle.properties`:

| Property | Purpose | Default |
|---|---|---|
| `launcher_name` | App label + data-dir identity | `Astra` |
| `launcher_app_name` | Full display name | `Astra Launcher` |
| `launcher_short_name` | Short name used in user agents | `Astra` |
| `url_home` | Fork home page (update/about links) | `https://github.com/astra-launcher/astra` |
| `launcher_version_code` | Android versionCode | `10000` |
| `launcher_version_name` | Android versionName | `1.0.0` |
| `astra_store_password` | Release keystore password (unset in git) | from env `STORE_PASSWORD` or `.store_password.txt` |
| `astra_key_password` | Release key password (unset in git) | from env `KEY_PASSWORD` or `.key_password.txt` |
| `oauth_client_id` | Microsoft OAuth client id for MS login | unset (offline login needs none) |
| `curseforge_api_key` | CurseForge API key for mod downloads | unset |

In-app settings that matter for performance live under Settings: memory
allocation (defaults to ~55% of device RAM, minimum 1536 MB where the device
allows), renderer selection, and custom JVM args. When no custom GC is set, the
launcher injects a tuned G1 baseline (`G1NewSizePercent=20`,
`G1ReservePercent=20`, `MaxGCPauseMillis=40`, `G1HeapRegionSize=16M`).

## Build, test, deploy

```bash
./gradlew :engine:test                             # Kotlin engine tests (real 26.3 manifest)
cd engine-rs && cargo test                         # Rust engine tests + device parity test
cd engine-rs && cargo build --release --target aarch64-linux-android && \
  cargo build --release --target x86_64-linux-android   # rebuild libbasalt_engine.so
./gradlew :ZalithLauncher:assembleDebug            # universal debug APK
./gradlew :ZalithLauncher:assembleDebug -Darch=x86_64   # single-ABI debug APK
./gradlew :ZalithLauncher:assembleRelease          # release APK, signed with astra.jks
./gradlew :ZalithLauncher:assembleRelease -Darch=arm64  # arm64-only release APK
```

Builds need JDK 21 (the toolchain compiles with it) and an Android SDK with
platform 37, build-tools 37, NDK 25.2.9519653, and accepted licenses.

## Architecture

```
AstraLauncher/
  engine-rs/             the launch engine in Rust (crate basalt_engine):
                         manifest parsing, library rules, classpath, memory/GC
                         policy, arg assembly, exec strategy, JNI surface;
                         cargo test runs against the real 26.3 manifest
  cli/                   the Linux launcher (basalt CLI): install, list, play,
                         offline accounts; packaged as an AppImage
  packaging/appimage/    AppDir + build recipe for the AppImage
  website/               the product site (Vite + React + Tailwind v4)
  engine/                the Kotlin reference engine (same scope, same tests)
  ZalithLauncher/        the app: Compose UI, settings, accounts, downloads, launch pipeline
    src/main/java/com/movtery/zalithlauncher/
      game/launch/       JVM launch pipeline, arg assembly, GC policy via Rust
      engine/            RustEngine JNI bridge with Kotlin fallback
      game/download/     version/asset download engine (official Mojang endpoints)
      ui/screens/        Compose screens (home, download, accounts, settings, game)
      ui/theme/          Astra palette, Starfield backdrop, Sora + Geist typography
      components/jre/    bundled runtime unpacking (jre-8/17/21/25)
      jni/               native bridge (EGL/input/linker hooks), upstream
      jniLibs/           libbasalt_engine.so (x86_64, arm64) built by cargo
    src/main/assets/runtimes/  bionic JRE builds per Java version
  LWJGL/                 upstream patched LWJGL (3.3.3, 3.4.1)
  Terracotta/            multiplayer room client
  Guide/ CardGrid/ ColorPicker/ InputMap/ LayerController/   UI modules
```

## Known limitations

- Microsoft login is disabled by default (no OAuth client id configured).
  Configure `oauth_client_id` with your own Azure app id to enable it.
- The in-app upgrade check points at the fork's info repo; until that repo
  publishes release metadata, the check quietly reports nothing.
- Upstream seasonal festival effects are off by default.
- Modloader installers for versions newer than 26.3 depend on the upstream
  modloader metadata sources catching up.
- The release keystore is not in this repository. `assembleRelease` needs your
  own `ZalithLauncher/astra.jks` plus `STORE_PASSWORD` / `KEY_PASSWORD` in the
  environment (or the untracked `.store_password.txt` / `.key_password.txt`).
  Debug builds sign with the committed public debug key and need nothing.

## License

GPL-3.0-or-later, inherited from
[ZalithLauncher 2](https://github.com/ZalithLauncher/ZalithLauncher2) by
MovTery and contributors. Full text in [LICENSE](LICENSE).

Engine boundary: the launch engine (`engine-rs/`, `cli/`) is first-party work in
this repository. The Android runtime core (bionic JRE builds, patched LWJGL,
GL renderers, input bridge) is upstream GPL code, kept with its lineage intact.
See [PROVENANCE.md](PROVENANCE.md) for the line between the two.


LTW is separately licensed under LGPL-3.0 by artDev, SerpentSpirale, CADIndie
and contributors; its dependency notices are preserved in the
[complete source archive](third_party/ltw/source.tar.gz).
See [LTW licensing / replacement instructions](third_party/ltw/README.md).

### Built-in renderer update

MobileGlues and SimpleFPEWrapper are bundled from ZalithLauncher2, with global and per-version configuration. They have no launcher-side maximum Minecraft version; native GPU compatibility still needs device testing. See [renderer compatibility and binary provenance](docs/BUILTIN_RENDERERS.md).
