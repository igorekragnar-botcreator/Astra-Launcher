# Built-in MobileGlues and SimpleFPEWrapper

Astra now bundles two additional GLES renderer choices, ported from
[ZalithLauncher2 PR #2147](https://github.com/ZalithLauncher/ZalithLauncher2/pull/2147),
merge `5795412b3889c8ca4df360e2d9e3b517dee5c66e` (GPL-3.0-or-later).
The Kotlin headers, original renderer IDs/UUIDs and upstream attribution are retained.

## Selecting a renderer

In **Settings → Renderer**, select **MobileGlues** or **SimpleFPEWrapper**.
The gear beside the selected renderer opens its configuration. The renderer
selector in a version's configuration has the same gear for per-version overrides.
Per-version values override global values; untouched fields retain upstream defaults.
Resetting a version returns it to the global settings; resetting the global dialog
restores upstream defaults. Existing V2 plugins retain their previous storage and UI.

- **MobileGlues:** Minecraft 1.17+, no launcher maximum; OpenGL 4.0 summary.
  Its EGL and GL dispatch both use `libmobileglues.so`. Its settings are merged
  atomically into private `mobileglues/config.json`; resetting removes only keys
  previously managed by the launcher, preserving manually added keys.
- **SimpleFPEWrapper:** upstream standalone renderer, no launcher minimum/maximum;
  OpenGL 2.1 compatibility / 3.2+ summary. It uses the system `libEGL.so`, not a
  nonexistent copy in the application's native directory.
- Neither renderer receives the shared Mesa/Zink 4.6 overrides. Existing selections
  and the first-entry Krypton fallback are unchanged. When that renderer is outside
  its advertised range, launch-time compatibility selection can fall back to MobileGlues.

This removes the launcher-side block for 1.21.5, 26.3 and 26.4+ on these two
choices. It is **not** a promise that every future Minecraft release, GPU, shader
or mod works. Native gameplay still needs physical-device testing.

## Why not just remove the older caps?

The checked upstream main `026852f` still caps Krypton/NG-GL4ES and Kopper Zink
at `26.3-snapshot-3` (displayed as `26.2`). Their AARs are byte-identical to Astra's:
no replacement or raised cap is justified. Astra's optional LTW remains unchanged,
with its existing 1.17–26.2 range, pinned source and rebuild instructions in
[MOJO_RENDERING.md](MOJO_RENDERING.md). A cap is not evidence of native support.
The upstream main SFPEW layering refactor is intentionally not mixed into this
standalone-renderer port; its new AARs are not interchangeable with PR #2147.

## Binary provenance and licensing

The two AARs are copied **unchanged** from the same PR #2147 merge revision as the
renderer/configuration implementation. Each contains arm64-v8a, armeabi-v7a, x86
and x86_64 ELF libraries. `BuiltinWrappersTest` pins SHA-256 and ELF machine types.

| AAR | SHA-256 |
| --- | --- |
| `MobileGlues-release.aar` | `08e901726be96558c3193ec61aad1d0543c7fb237fcbe5a553e4ac8e07f17612` |
| `SimpleFPEWrapper-release.aar` | `d7b6fd641f34fb804caff84ae1a39f68ee9f684f6e764cbff8c83426a6ea90c2` |

- MobileGlues: Copyright 2025–2026 MobileGL-Dev; LGPL-2.1;
  [source](https://github.com/MobileGL-Dev/MobileGlues).
- SimpleFPEWrapper: Copyright 2026 MobileGL-Dev; LGPL-3.0;
  [source](https://github.com/MobileGL-Dev/SimpleFPEWrapper).
- License text and source links appear in the launcher's open-source licenses.
- Native libraries are upstream prebuilt artifacts, not locally rebuilt here;
  upstream's exact native build-source mapping was not independently established.
  No release publication or signing is part of this change.

## Verification scope

JVM regression tests cover renderer registration, stable identifiers, version-aware
selection through 26.4 and a future-version example, preserved legacy caps, config
precedence/reset/coercion, sparse version-file persistence, managed JSON reset,
and binary ABI/hash checks. Production Compose screenshot fixtures show the
renderer picker and configuration dialog; they do not load a game or exercise a GPU.
Kotlin compilation, the full JVM suite, lintDebug and arm64 assembleDebug are the
build checks. See the pull request for actual counts and baseline lint comparison.
