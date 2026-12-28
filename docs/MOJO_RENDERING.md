# Mojo renderer / SDL compatibility review

Reviewed 2026-12-28 against Astra Horizon `c0e5ad548469f8ff28515d04b0a74e3c7d38ed8e`.
This change vendors LTW only. It does **not** claim Adreno 8xx support,
higher FPS, Minecraft 26.3 support or a complete MojoSDL migration.

## Upstream inputs

| Project | Reviewed source | Result |
| --- | --- | --- |
| [MojoLauncher](https://github.com/MojoLauncher/MojoLauncher) | `a7593f3ce1bdd8a2d0c820b59f9c7ee2f2713fc7` | `GameRenderer` / `MesaRenderSpec`, `Platform`, JNI CMake and Android CI |
| [LTW](https://github.com/MojoLauncher/LTW) | `ec0e899247bf79e93159c9e63e01cad2a54449d4` | No GitHub releases; official successful CI AAR available and vendored with full source |
| [MojoSDL](https://github.com/MojoLauncher/MojoSDL) | `4c885be285a358eafd217777a3ec45dd883c3f29` | No GitHub releases; source plus launcher-specific Java/JNI integration |

## Shipped: opt-in LTW

LTW translates desktop core-profile GL to the system GLES driver. Its official
AAR has all four Astra ABIs. The launcher's existing `opengles*` native branch
already creates GLES contexts and resolves GL through `eglGetProcAddress`.
Using `opengles3_ltw`, `LIBGL_ES=3` and `POJAVEXEC_EGL=libltw.so` routes both
context creation and GL resolution through LTW. LTW's own `LIBGL_EGL=libEGL.so`
selects the real Android EGL library, avoiding recursive loading.

LTW is appended after the existing renderers, only when `libltw.so` is present
in the installed native-library directory. Existing identifiers, saved choices,
plugins and the Krypton Wrapper fallback order remain unchanged. Mesa-specific
environment overrides (especially forced GL 4.6 / GLSL 460) do not apply to LTW.
LTW keeps its upstream advertised GL 3.3 default.

The selectable range is deliberately conservative: Minecraft 1.17–26.2.
Older fixed-function games and newer SDL-based versions are excluded from LTW
selection. This range is a selection policy, **not** a device compatibility
certification. Native GPU rendering, mods and shader packs still require
physical-device testing. See [the dependency record](../third_party/ltw/README.md)
for hashes, licenses, complete source and rebuild / replacement instructions.

## Held back: Turnip for Adreno 8xx, Freedreno and Zink

Mojo uses `libEGL_mesa.so` with `MojoExec.prepareEgl(...)` for Mesa's desktop
EGL path; Turnip is preloaded through mojoexec. Its Android CI fetches Mesa
from `MojoLauncher/mesa-unified2`, workflow `android.yml`, branch `mojo/26.3`,
artifact `mesa-aar`, using `MESA_ACTIONS`. The repository API returned 404
for the connected account during this review. No publicly inspectable matching
Mesa source / standalone prebuilt was obtained through that path. This does
not establish that Mesa or Adreno 8xx support is unavailable elsewhere.

Astra's Freedreno and AstraGL use the OSMesa bridge (`gallium_freedreno` /
`vulkan_zink`); Kopper Zink uses its paired `libglxshim.so` + `libEGL_mesa.so`.
Copying Mojo's EGL library over these does not preserve those ABI contracts.
Extracting random libraries from Mojo's launcher APK would also lose the
source/build pairing and loader assumptions. Existing Mesa/Turnip binaries,
driver plugins and system-driver switch are preserved unchanged.

Before replacing them, obtain an immutable driver build plus corresponding
source/licenses; verify `loadTurnipVulkan` / namespace loading and OSMesa or
EGL entry points for each ABI. Test an actual Adreno 8xx on its Android/kernel
version: game launch, world rendering, resume, Vulkan device creation and
fallback to the system driver. A JVM test cannot certify any of these.

## Held back: full MojoSDL replacement

Astra **already bundles SDL3** (and SDL2 compatibility) in `SDL-release.aar`.
Its `org.libsdl.app` Java integration and native `sdl_hook.c`,
`sdl_dlopen_hook.c`, `input_bridge_v3.c` cooperate with the embedded game JVM.
They handle Android surface ownership, SDL initialization, EGL compatibility,
primary-window reuse/refcounts, mouse grabbing, text input and controllers.

MojoSDL's Java API lives under `git.mojo.sdl`; MojoLauncher connects it through
the `Platform` backends and mojoexec and links SDL/GLFW/mojoexec into its JNI
library. It cannot replace Astra's AAR alone. A full migration needs Java
callback/input adapters, NDK/CMake or ndk-build linkage, matching JNI symbols,
surface lifecycle ownership and a coordinated LWJGL runtime integration.
Replacing only `libSDL3.so` can break controls or surface callbacks even if
the launcher compiles.

No SDL library or native input hook is changed in this PR. Required device
acceptance for a future port: GLFW and SDL games, touch/mouse/keyboard,
IME open/type/close, gamepad hotplug, rotation/background/resume, resolution
changes, window reuse/destruction, audio and clean exit. Until then the
existing SDL3 path is retained, and LTW is not offered for SDL-era versions.

## Verification scope

JVM tests cover optional-library registration, stable fallback, version bounds,
GLES3/EGL wiring and Mesa environment policy. The renderer-picker screenshot
uses the actual production settings component with a native-library presence
fixture; it does not load LTW or run Minecraft. Native packaging / ELF checks
verify shipped ABI contents and system-library dependencies, not rendering.
No performance or new GPU support claims should be made without device runs.
