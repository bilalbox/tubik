# Desktop natives (plan 036)

## Host DSP (`tubik_dsp_jni`)

| OS | How | Packaged into |
|---|---|---|
| Linux / macOS | `./gradlew :app:buildHostTubikDspJni` | `appResourcesRootDir/<linux\|macos>/` via `syncDesktopDspLibs` |
| Windows | `tools/release/build_windows_tubik_dsp_jni.ps1` (MSVC or clang-cl + NuGet `Microsoft.ML.OnnxRuntime` for `onnxruntime.lib`) | `appResourcesRootDir/windows/` when the build succeeds |

Missing Windows libs are intentional fail-closed: Music Removal stays silent / overload-muted. The desktop-release Windows job runs the PowerShell script with `continue-on-error: true` until a Windows runner validates the link step.

`TUBIK_ORT_WIN_DIR` must point at a tree with `include/` + `lib/onnxruntime.lib`. The build script assembles that from the [`Microsoft.ML.OnnxRuntime`](https://www.nuget.org/packages/Microsoft.ML.OnnxRuntime) nupkg matching `gradle/libs.versions.toml` (Microsoft stopped publishing the old GitHub `onnxruntime-win-x64-*.zip` archives). The Maven `onnxruntime` jar still supplies the runtime `onnxruntime.dll` copied next to the JNI library.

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

`.github/workflows/desktop-youtube-canary.yml` is `workflow_dispatch`-only (scheduled runs were removed due to GitHub-hosted datacenter IP bot blocks; see `#29`). Not part of `gate.sh`. Run it locally before desktop releases, and weekly with a systemd user timer to notice when YouTube starts to require PoTokens:

```bash
tools/release/youtube_canary.py run
tools/release/youtube_canary.py install --report-issue
```

It exits with 1 only when two runs in a row find the streams blocked. A bot check, a lost connection or a broken build is reported as inconclusive. `--report-issue` then opens a public issue with `gh`, holding only video IDs and result categories.
