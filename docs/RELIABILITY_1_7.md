# Reliability changes in 1.7

GPL-3.0-or-later. Astra retains the ZalithLauncher and Basalt attribution.

## Control-layout interoperability

`ControlManager.importControl` detects native ZL2 and FCL v21 JSON. The pure
`convertLayout` and `exportFcl` entry points also work without storage access.
The bridge preserves layout metadata, button layers, visibility, positions,
absolute/percentage sizes, keyboard bindings, toggle and swipe flags. FCL
LWJGL2 key codes are mapped with the existing InputMap module, not treated as GLFW.

This is **not full FCL compatibility**. Direction pads, custom button styles,
pointer-follow/movable buttons, long/double/click actions, group bindings and
launcher-specific actions are rejected with an explicit conversion error.
ZL2 joystick/text widgets, wrap-content sizing, conditional layers and
non-key bindings likewise cannot be exported. This prevents silent loss of
unsupported control behaviour. Default appearance and default-language text are
used; exact theme/font/localization fidelity is not promised. Coordinate export
rounds to FCL's 0.1% precision. Conversion does not overwrite the source file.

The FCL schema was checked against FCL-Team/FoldCraftLauncher's `Controller`,
`ControlViewGroup`, `BaseInfoData` and `ButtonEventData` serializers.
No FCL implementation code was copied.

## Log-upload privacy

Every `AbstractAPI` HTTP upload (including mirrors and future callers) filters
common OAuth/access/refresh/ID tokens, authorization headers, client secrets,
password labels, JWT-shaped values, OAuth callback codes and common private
Windows/macOS/Linux/Android paths. The bounded 2 MiB read remains in place.
Local log files are unchanged.

The filter is best-effort, not a guarantee that arbitrary mod output contains
no personal data. Users should still review logs before sharing them.

## Renderer selection

Missing renderer plugins no longer index an empty registry. Fallback chooses
the first compatible registered renderer when a Minecraft version is supplied;
fallback-disabled or no-compatible-renderer cases leave selection invalid.
Existing lookup-only callers may omit the version. Every game launch revalidates
the selection against the actual Minecraft version before loading native code,
including a cached selection left by another screen or an earlier launch.
If no compatible renderer is registered, launch stops with an explicit error.
This checks declared version ranges, not GPU/driver/native-library capability.
