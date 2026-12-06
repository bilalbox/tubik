# Build tubik_dsp_jni.dll + onnxruntime.dll for Windows desktop packaging (plan 036).
#
# Prerequisites (windows-latest / VS 2022+ Build Tools):
#   - JDK 21, Android SDK cmake 3.22.1 (or cmake on PATH), Ninja recommended
#   - MSVC or clang-cl
#
# The Maven ORT jar ships onnxruntime.dll but not the import library. Microsoft no longer
# publishes the onnxruntime-win-x64-<ver>.zip on GitHub releases (404 as of ORT 1.32).
# This script downloads Microsoft.ML.OnnxRuntime from nuget.org (same binaries), lays out
# include/ + lib/onnxruntime.lib for TUBIK_ORT_WIN_DIR, then runs :app:buildHostTubikDspJni.
#
# Usage (from repo root, in "x64 Native Tools" or a VS developer shell):
#   powershell -File tools/release/build_windows_tubik_dsp_jni.ps1
#
# Outputs:
#   app/build/generated/host-tubik-dsp-jni/lib/tubik_dsp_jni.dll
#   app/build/generated/host-tubik-dsp-jni/lib/onnxruntime.dll
#   (+ onnxruntime_providers_shared.dll when present)
#
# Fail-closed packaging still ships without these libs if this script is skipped.

$ErrorActionPreference = "Stop"
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..\..")
Set-Location $RepoRoot

function Get-OrtVersion {
    $toml = Get-Content -Raw (Join-Path $RepoRoot "gradle\libs.versions.toml")
    $m = [regex]::Match($toml, 'onnxruntime\s*=\s*"([^"]+)"')
    if (-not $m.Success) { throw "onnxruntime version not found in gradle/libs.versions.toml" }
    return $m.Groups[1].Value
}

function Ensure-OrtWinSdk([string]$OrtVersion, [string]$CacheRoot) {
    $SdkDir = Join-Path $CacheRoot "onnxruntime-win-x64-$OrtVersion"
    $Marker = Join-Path $SdkDir "lib\onnxruntime.lib"
    if (Test-Path $Marker) { return $SdkDir }

    # Expand-Archive only accepts .zip; NuGet packages are zips with a .nupkg suffix.
    $ZipPath = Join-Path $CacheRoot "Microsoft.ML.OnnxRuntime.$OrtVersion.zip"
    $Url = "https://www.nuget.org/api/v2/package/Microsoft.ML.OnnxRuntime/$OrtVersion"
    New-Item -ItemType Directory -Force -Path $CacheRoot | Out-Null
    if (-not (Test-Path $ZipPath) -or (Get-Item $ZipPath).Length -eq 0) {
        Write-Host "Downloading $Url"
        $maxAttempts = 4
        for ($attempt = 1; $attempt -le $maxAttempts; $attempt++) {
            try {
                if (Test-Path $ZipPath) { Remove-Item -Force $ZipPath }
                # Prefer curl.exe on windows-latest: more reliable for large NuGet packages than
                # Invoke-WebRequest (which has failed CI with unexpected EOF / 0-byte streams).
                $curl = Get-Command curl.exe -ErrorAction SilentlyContinue
                if ($curl) {
                    & curl.exe -fL --retry 3 --retry-delay 2 -o $ZipPath $Url
                    if ($LASTEXITCODE -ne 0) { throw "curl.exe exited $LASTEXITCODE" }
                } else {
                    Invoke-WebRequest -Uri $Url -OutFile $ZipPath
                }
                if (-not (Test-Path $ZipPath) -or (Get-Item $ZipPath).Length -eq 0) {
                    throw "Downloaded ORT nupkg is missing or empty"
                }
                break
            } catch {
                Write-Host "ORT NuGet download attempt $attempt/$maxAttempts failed: $_"
                if ($attempt -eq $maxAttempts) { throw }
                Start-Sleep -Seconds (5 * $attempt)
            }
        }
    }

    $Extract = Join-Path $CacheRoot "nupkg-$OrtVersion"
    if (Test-Path $Extract) { Remove-Item -Recurse -Force $Extract }
    New-Item -ItemType Directory -Force -Path $Extract | Out-Null
    Expand-Archive -Path $ZipPath -DestinationPath $Extract -Force

    $IncSrc = Join-Path $Extract "build\native\include"
    $LibSrc = Join-Path $Extract "runtimes\win-x64\native"
    if (-not (Test-Path (Join-Path $IncSrc "onnxruntime_c_api.h"))) {
        throw "NuGet package missing build/native/include/onnxruntime_c_api.h"
    }
    if (-not (Test-Path (Join-Path $LibSrc "onnxruntime.lib"))) {
        throw "NuGet package missing runtimes/win-x64/native/onnxruntime.lib"
    }

    if (Test-Path $SdkDir) { Remove-Item -Recurse -Force $SdkDir }
    New-Item -ItemType Directory -Force -Path (Join-Path $SdkDir "include") | Out-Null
    New-Item -ItemType Directory -Force -Path (Join-Path $SdkDir "lib") | Out-Null
    Copy-Item -Path (Join-Path $IncSrc "*") -Destination (Join-Path $SdkDir "include") -Recurse -Force
    Copy-Item -Path (Join-Path $LibSrc "onnxruntime.lib") -Destination (Join-Path $SdkDir "lib") -Force
    # Optional: keep DLL next to .lib for local inspection (Gradle still copies from Maven jar).
    Copy-Item -Path (Join-Path $LibSrc "onnxruntime.dll") -Destination (Join-Path $SdkDir "lib") -Force
    if (Test-Path (Join-Path $LibSrc "onnxruntime_providers_shared.dll")) {
        Copy-Item -Path (Join-Path $LibSrc "onnxruntime_providers_shared.dll") `
            -Destination (Join-Path $SdkDir "lib") -Force
    }
    if (-not (Test-Path $Marker)) {
        throw "Failed to assemble ORT win SDK under $SdkDir"
    }
    return $SdkDir
}

$OrtVersion = Get-OrtVersion
$CacheRoot = Join-Path $RepoRoot "app\build\ort-win-sdk"
$SdkDir = Ensure-OrtWinSdk -OrtVersion $OrtVersion -CacheRoot $CacheRoot

$env:TUBIK_ORT_WIN_DIR = $SdkDir
Write-Host "TUBIK_ORT_WIN_DIR=$env:TUBIK_ORT_WIN_DIR"

# Prefer a real Windows cmake on PATH. ANDROID_HOME's cmake/3.22.1/bin/cmake is often a Linux
# ELF when the SDK is shared with WSL; Gradle falls back to the bare name "cmake".
$VsCmake = @(
    "${env:ProgramFiles}\Microsoft Visual Studio\18\Community\Common7\IDE\CommonExtensions\Microsoft\CMake\CMake\bin",
    "${env:ProgramFiles}\Microsoft Visual Studio\2022\Community\Common7\IDE\CommonExtensions\Microsoft\CMake\CMake\bin",
    "${env:ProgramFiles}\Microsoft Visual Studio\2022\BuildTools\Common7\IDE\CommonExtensions\Microsoft\CMake\CMake\bin",
    "${env:ProgramFiles}\CMake\bin"
) | Where-Object { Test-Path (Join-Path $_ "cmake.exe") } | Select-Object -First 1
if ($VsCmake) {
    $env:PATH = "$VsCmake;$env:PATH"
    Write-Host "Using cmake from $VsCmake"
}

# CMake prints warnings on stderr; with $ErrorActionPreference=Stop that aborts the
# PowerShell pipeline before the compile finishes. Run via cmd so only the exit code matters.
$prevEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
cmd /c "gradlew.bat :app:buildHostTubikDspJni --no-daemon"
$gradleExit = $LASTEXITCODE
$ErrorActionPreference = $prevEap
if ($gradleExit -ne 0) { exit $gradleExit }

$LibDir = Join-Path $RepoRoot "app\build\generated\host-tubik-dsp-jni\lib"
Get-ChildItem $LibDir | ForEach-Object { Write-Host "built $($_.Name)" }
