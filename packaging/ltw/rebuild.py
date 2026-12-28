#!/usr/bin/env python3
"""Verify and rebuild the vendored LTW source; never overwrite the upstream AAR."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tarfile
import tempfile

ROOT = Path(__file__).resolve().parents[2]
FILES = {
    "ZalithLauncher/libs/ltw-release.aar": "d16d2fb2b1477d45d389f9ccc5ec8c08040ac21db07f89b2a34d20d6ce9f34f1",
    "third_party/ltw/source.tar.gz": "a70a6ecb399b1395622467c444d500246e8fda8fcbd15ad37207e1179087076f",
}
NDK_VERSION = "28.2.13676358"

def require(condition, message):
    if not condition:
        raise SystemExit(message)

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="verify inputs and tools without building")
    parser.add_argument("--abi", choices=("arm64-v8a", "armeabi-v7a", "x86", "x86_64"), default="arm64-v8a")
    parser.add_argument("--out", type=Path, default=Path("/tmp/astra-ltw-rebuild"))
    args = parser.parse_args()
    for name, expected in FILES.items():
        path = ROOT / name
        require(path.is_file(), f"Missing {name}; restore the vendored dependency from git.")
        require(hashlib.sha256(path.read_bytes()).hexdigest() == expected,
                f"Hash mismatch: {name}; restore it from git or review/update the dependency hashes.")
        print(f"SHA-256 OK: {name}")
    for tool in ("cmake", "ninja"):
        require(shutil.which(tool), f"Missing {tool}; install {tool} and retry.")
    value = os.environ.get("ANDROID_NDK_HOME")
    require(value, f"Set ANDROID_NDK_HOME to an installed Android NDK {NDK_VERSION}.")
    ndk = Path(value)
    props = ndk / "source.properties"
    require(props.is_file() and f"Pkg.Revision = {NDK_VERSION}" in props.read_text(),
            f"Install NDK {NDK_VERSION} with sdkmanager and set ANDROID_NDK_HOME to its directory.")
    toolchain = ndk / "build/cmake/android.toolchain.cmake"
    require(toolchain.is_file(), "NDK toolchain missing; reinstall NDK and retry.")
    print(f"Tools OK: CMake, Ninja, NDK {NDK_VERSION}")
    if args.check:
        print("Dry-run OK; no files changed.")
        return
    out = args.out.resolve() / args.abi
    require(not out.exists(), f"Output exists: {out}; choose a fresh --out to avoid stale build results.")
    out.mkdir(parents=True)
    with tempfile.TemporaryDirectory(prefix="astra-ltw-") as temporary:
        with tarfile.open(ROOT / "third_party/ltw/source.tar.gz") as archive:
            # The archive is hash-verified above; do not accept arbitrary archives.
            archive.extractall(temporary)
        source = Path(temporary) / "LTW-ec0e899/ltw/src/main/tinywrapper"
        build = Path(temporary) / "build"
        subprocess.run(["cmake", "-S", str(source), "-B", str(build), "-G", "Ninja",
                        f"-DCMAKE_TOOLCHAIN_FILE={toolchain}", f"-DANDROID_ABI={args.abi}",
                        "-DANDROID_PLATFORM=android-21", "-DANDROID_STL=c++_static",
                        "-DCMAKE_BUILD_TYPE=Release"], check=True)
        subprocess.run(["cmake", "--build", str(build), "--parallel", "2"], check=True)
        shutil.copy2(build / "libltw.so", out / "libltw.so")
    print(f"Built {out / 'libltw.so'}; replace the matching ABI in the AAR and rebuild Astra.")

if __name__ == "__main__":
    main()
