# LTW dependency

Large Thin Wrapper by artDev, SerpentSpirale, CADIndie and contributors.
LTW is **LGPL-3.0**; its bundled dependencies retain their original notices.
Astra remains GPL-3.0-or-later, derived from ZalithLauncher 2 / Basalt.

- Source: https://github.com/MojoLauncher/LTW
- Commit: `ec0e899247bf79e93159c9e63e01cad2a54449d4` (2026-12-23).
- Binary: `ZalithLauncher/libs/ltw-release.aar`, unchanged official `output-aar`
  artifact from successful [Android CI run 51320194280](https://github.com/MojoLauncher/LTW/actions/runs/51320194280).
- AAR SHA-256: `d16d2fb2b1477d45d389f9ccc5ec8c08040ac21db07f89b2a34d20d6ce9f34f1`.
- `source.tar.gz` is the complete, unmodified corresponding source, including
  Gradle/CMake build files and dependency notices, produced by
  `git archive --format=tar.gz --prefix=LTW-ec0e899/ ec0e899247bf79e93159c9e63e01cad2a54449d4`.
- Source SHA-256: `a70a6ecb399b1395622467c444d500246e8fda8fcbd15ad37207e1179087076f`.

The AAR contains `libltw.so` for arm64-v8a, armeabi-v7a, x86 and x86_64.
It needs only Android system liblog/libm/libdl/libc; it does not need mojoexec
or a replacement SDL. Each ABI exports `eglGetProcAddress`, context creation
and the OpenGL entry points used by the existing GLFW bridge.

## Rebuilding / replacing

The original upstream build is `./gradlew :ltw:assembleRelease` after extracting
the source. It uses NDK 28.2.13676358. Alternatively, the native-only helper
below builds one ABI without Gradle downloads:

```sh
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/28.2.13676358"
python3 packaging/ltw/rebuild.py --check
python3 packaging/ltw/rebuild.py --abi arm64-v8a --out /tmp/astra-ltw-rebuild
```

Requires Python 3.10+, CMake, Ninja and NDK 28.2.13676358. The helper verifies
the committed binary/source hashes, extracts to a temporary directory, and
builds the unmodified source with API 21 and static libc++ as in the AAR.
Its output is a replacement `libltw.so`, not a byte-identical AAR (upstream
embeds build date / Git metadata). Replace `jni/<ABI>/libltw.so` in a copy of
the AAR, or remove the AAR and put rebuilt libraries in the app's `jniLibs/`
directories, then rebuild Astra with your own signing key. Do not package both
copies. Astra loads LTW dynamically, so modified LGPL libraries can be relinked
without changes to the launcher sources. Keep the source and notices with
redistributions, and update the recorded hashes when intentionally replacing
the dependency.
