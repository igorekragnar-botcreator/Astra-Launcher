#requires -Version 5.1
<#
.SYNOPSIS
    Cross-compiles the go-core JNI bridge into libastra_core.so for Android.

.DESCRIPTION
    Uses the Android NDK clang as the cgo C compiler. Output layout matches the
    jniLibs source directory expected by the app module:

        <OUT_DIR or go-core/dist>/<abi>/libastra_core.so

    OUT_DIR (or -OutRoot) is the root that receives one sub-directory per ABI,
    which is exactly what Gradle passes as a static jniLibs source directory.

.EXAMPLE
    .\scripts\build-android.ps1
    .\scripts\build-android.ps1 -Abi armeabi-v7a -Ndk "C:\Android\Sdk\ndk\27.2.12479018"
#>
param(
    [ValidateSet("arm64-v8a", "armeabi-v7a")]
    [string]$Abi = "arm64-v8a",
    [string]$Ndk = $env:ANDROID_NDK_HOME,
    [string]$ApiLevel = "26",
    [string]$OutRoot = $env:OUT_DIR,
    [switch]$Strip
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

if (-not $Ndk) {
    $sdk = $env:ANDROID_HOME
    if (-not $sdk) { $sdk = $env:ANDROID_SDK_ROOT }
    if (-not $sdk) { $sdk = Join-Path $env:LOCALAPPDATA "Android\Sdk" }
    $ndkRoot = Join-Path $sdk "ndk"
    if (Test-Path $ndkRoot) {
        $Ndk = (Get-ChildItem $ndkRoot -Directory | Sort-Object Name -Descending | Select-Object -First 1).FullName
    }
}
if (-not $Ndk -or -not (Test-Path $Ndk)) {
    throw "Android NDK not found. Pass -Ndk <path> or set ANDROID_NDK_HOME."
}

$hostTag = if ($IsWindows -or $env:OS -eq "Windows_NT") { "windows-x86_64" } else { "unknown" }
$bin = Join-Path $Ndk "toolchains\llvm\prebuilt\$hostTag\bin"
if (-not (Test-Path $bin)) { throw "NDK toolchain not found at $bin" }

switch ($Abi) {
    "arm64-v8a" {
        $goarch = "arm64"
        $cc = Join-Path $bin "aarch64-linux-android$ApiLevel-clang.cmd"
    }
    "armeabi-v7a" {
        $goarch = "arm"
        $cc = Join-Path $bin "armv7a-linux-androideabi$ApiLevel-clang.cmd"
        $env:GOARM = "7"
    }
}
if (-not (Test-Path $cc)) { throw "Compiler wrapper not found: $cc" }
if (-not $OutRoot) { $OutRoot = Join-Path $root "dist" }
$OutputDir = Join-Path $OutRoot $Abi
New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null
$out = Join-Path $OutputDir "libastra_core.so"

$env:CGO_ENABLED = "1"
$env:GOOS = "android"
$env:GOARCH = $goarch
$env:CC = $cc
$env:GOTOOLCHAIN = "local"

# -Wl,-z,max-page-size=16384 keeps the library loadable on 16 KB page devices
# (Android 15+ arm64). -s -w strips the symbol table and DWARF.
$ldflags = "-s -w -extldflags=-Wl,-z,max-page-size=16384"

Push-Location $root
try {
    & go build -buildmode=c-shared -trimpath -buildvcs=false -ldflags $ldflags -o $out ./jni
    if ($LASTEXITCODE -ne 0) { throw "go build failed with exit code $LASTEXITCODE" }
} finally {
    Pop-Location
}

if ($Strip) {
    $strip = Join-Path $bin "llvm-strip.cmd"
    if (Test-Path $strip) { & $strip --strip-unneeded $out }
}

Write-Host "built $out ($([math]::Round((Get-Item $out).Length / 1MB, 2)) MB)"
