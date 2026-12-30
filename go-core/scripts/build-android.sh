#!/usr/bin/env bash
# Cross-compiles go-core into go-core/dist/<abi>/libastra_core.so using the NDK clang.
#
#   ./scripts/build-android.sh                 # arm64-v8a, API 26
#   ABI=armeabi-v7a ./scripts/build-android.sh
#   NDK=/path/to/ndk ./scripts/build-android.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ABI="${ABI:-arm64-v8a}"
API="${API:-26}"
# OUT_DIR is the root that receives one sub-directory per ABI (default: go-core/dist),
# matching the static jniLibs source directory layout used by Gradle.
DIST_ROOT="${OUT_DIR:-$ROOT/dist}"
OUT_DIR="$DIST_ROOT/$ABI"

win_to_unix() {
  if command -v cygpath >/dev/null 2>&1; then cygpath -u "$1"; else printf '%s' "$1"; fi
}

if [[ -z "${NDK:-}" ]]; then
  LOCALAPPDATA_UNIX=""
  if [[ -n "${LOCALAPPDATA:-}" ]]; then LOCALAPPDATA_UNIX="$(win_to_unix "$LOCALAPPDATA")"; fi
  for SDK in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Android/Sdk" "${LOCALAPPDATA_UNIX:+$LOCALAPPDATA_UNIX/Android/Sdk}"; do
    [[ -z "$SDK" ]] && continue
    SDK="$(win_to_unix "$SDK")"
    if [[ -d "$SDK/ndk" ]]; then
      NDK="$SDK/ndk/$(ls "$SDK/ndk" | sort -V | tail -n 1)"
      break
    fi
  done
fi
if [[ -z "${NDK:-}" || ! -d "$NDK" ]]; then
  echo "Android NDK not found. Set NDK=/path/to/ndk" >&2
  exit 1
fi

case "$(uname -s)" in
  Linux*)  HOST_TAG="linux-x86_64" ;;
  Darwin*) HOST_TAG="darwin-x86_64" ;;
  MINGW*|MSYS*|CYGWIN*) HOST_TAG="windows-x86_64" ;;
  *) echo "Unsupported host: $(uname -s)" >&2; exit 1 ;;
esac

BIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin"
case "$ABI" in
  arm64-v8a)
    GOARCH=arm64
    CC="$BIN/aarch64-linux-android${API}-clang"
    ;;
  armeabi-v7a)
    GOARCH=arm
    CC="$BIN/armv7a-linux-androideabi${API}-clang"
    export GOARM=7
    ;;
  *) echo "Unsupported ABI: $ABI" >&2; exit 1 ;;
esac

mkdir -p "$OUT_DIR"
OUT="$OUT_DIR/libastra_core.so"

export CGO_ENABLED=1 GOOS=android GOARCH="$GOARCH" CC="$CC" GOTOOLCHAIN=local
# 16 KB page alignment for Android 15+ arm64 devices; -s -w strips symbols and DWARF.
LDFLAGS="-s -w -extldflags=-Wl,-z,max-page-size=16384"

cd "$ROOT"
go build -buildmode=c-shared -trimpath -buildvcs=false -ldflags "$LDFLAGS" -o "$OUT" ./jni
echo "built $OUT ($(du -h "$OUT" | cut -f1))"
