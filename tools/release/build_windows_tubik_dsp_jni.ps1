# Build tubik_dsp_jni.dll + onnxruntime.dll for Windows desktop packaging (plan 036).
#
# Prerequisites (windows-latest / VS 2022 Build Tools):
#   - JDK 21, Android SDK cmake 3.22.1 (or cmake on PATH), Ninja recommended
#   - MSVC or clang-cl
#
# The Maven ORT jar ships onnxruntime.dll but not the import library. This script
# downloads the matching official win-x64 zip for include/ + lib/onnxruntime.lib,
# then runs :app:buildHostTubikDspJni.
#
# Usage (from repo root, in "x64 Native Tools" or a VS developer shell):
#   powershell -File tools/release/build_windows_tubik_dsp_jni.ps1
#
# Outputs:
#   app/build/generated/host-tubik-dsp-jni/lib/tubik_dsp_jni.dll
#   app/build/generated/host-tubik-dsp-jni/lib/onnxruntime.dll
#   (+ onnxruntime_providers_shared.dll when present)
#
# Not validated on Linux. Fail-closed packaging still ships without these libs.

$ErrorActionPreference = "Stop"
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..\..")
Set-Location $RepoRoot

function Get-OrtVersion {
    $toml = Get-Content -Raw (Join-Path $RepoRoot "gradle\libs.versions.toml")
    $m = [regex]::Match($toml, 'onnxruntime\s*=\s*"([^"]+)"')
    if (-not $m.Success) { throw "onnxruntime version not found in gradle/libs.versions.toml" }
    return $m.Groups[1].Value
}

$OrtVersion = Get-OrtVersion
$CacheRoot = Join-Path $RepoRoot "app\build\ort-win-sdk"
$ZipPath = Join-Path $CacheRoot "onnxruntime-win-x64-$OrtVersion.zip"
$SdkDir = Join-Path $CacheRoot "onnxruntime-win-x64-$OrtVersion"
$Url = "https://github.com/microsoft/onnxruntime/releases/download/v$OrtVersion/onnxruntime-win-x64-$OrtVersion.zip"

New-Item -ItemType Directory -Force -Path $CacheRoot | Out-Null
if (-not (Test-Path (Join-Path $SdkDir "lib\onnxruntime.lib"))) {
    if (-not (Test-Path $ZipPath)) {
        Write-Host "Downloading $Url"
        Invoke-WebRequest -Uri $Url -OutFile $ZipPath
    }
    if (Test-Path $SdkDir) { Remove-Item -Recurse -Force $SdkDir }
    Expand-Archive -Path $ZipPath -DestinationPath $CacheRoot -Force
    if (-not (Test-Path (Join-Path $SdkDir "lib\onnxruntime.lib"))) {
        throw "Extracted ORT zip missing lib/onnxruntime.lib under $SdkDir"
    }
}

$env:TUBIK_ORT_WIN_DIR = $SdkDir
Write-Host "TUBIK_ORT_WIN_DIR=$env:TUBIK_ORT_WIN_DIR"
& .\gradlew.bat :app:buildHostTubikDspJni --no-daemon
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$LibDir = Join-Path $RepoRoot "app\build\generated\host-tubik-dsp-jni\lib"
Get-ChildItem $LibDir | ForEach-Object { Write-Host "built $($_.Name)" }
