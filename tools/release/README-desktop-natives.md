# Desktop natives (plan 036)

## Host DSP (`tubik_dsp_jni`)

| OS | How | Packaged into |
|---|---|---|
| Linux / macOS | `./gradlew :app:buildHostTubikDspJni` | `appResourcesRootDir/<linux\|macos>/` via `syncDesktopDspLibs` |
| Windows | `tools/release/build_windows_tubik_dsp_jni.ps1` (MSVC or clang-cl + official ORT win-x64 zip for `onnxruntime.lib`) | `appResourcesRootDir/windows/` when the build succeeds |

Missing Windows libs are intentional fail-closed: Music Removal stays silent / overload-muted. The desktop-release Windows job runs the PowerShell script with `continue-on-error: true` until a Windows runner validates the link step.

`TUBIK_ORT_WIN_DIR` must point at an extracted [`onnxruntime-win-x64-<ver>.zip`](https://github.com/microsoft/onnxruntime/releases) (`include/` + `lib/onnxruntime.lib`). The Maven `onnxruntime` jar still supplies the runtime `onnxruntime.dll` copied next to the JNI library.

## JavaCPP / FFmpeg pre-extract

`syncDesktopJavacppNatives` unpacks the platform-classifier `javacpp` / `ffmpeg` jars into `appResourcesRootDir/<os>/javacpp-cache/`. At startup, `installJavacppCacheFromResources()` sets `org.bytedeco.javacpp.cachedir` to that directory when present so packaged apps (and macOS signing) do not rely on `~/.javacpp/cache`.

## Packaged smoke

```bash
./gradlew :desktopApp:createReleaseDistributable
tools/release/desktop_packaged_smoke.sh --release
tools/release/desktop_packaged_smoke.sh --release --fail-closed
```

The launcher accepts `--smoke` (headless DB + optional `--clip` decode + DSP / `--expect-dsp-missing`).

## YouTube canary

`.github/workflows/desktop-youtube-canary.yml` (weekly + `workflow_dispatch`) runs `DesktopYoutubeCanaryTest` with `TUBIK_YOUTUBE_CANARY=1`. Not part of `gate.sh`.
