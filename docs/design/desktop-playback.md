# Desktop playback engine (spike 033)

Date: 2026-12-02. Code: `spikes/033-playback/` (standalone Gradle build, not part of the main build). Machine: WSL2, 16 threads, **no GPU, no audio device, software Skia**. Every number below is indicative only.

## Question

Which desktop player can:
- draw video inside the Compose window, under the shared controls
- play what `PlaybackStreamResolver` hands it
- route all audio through `native/tubik-dsp` while keeping ADR-0002's invariants (fail closed, 64 ms compensated, ≤1.5×, Overload Mute, fade-in)
- ship on Windows, Linux and macOS without custom native builds?

## Recommendation

**JavaCV (bytedeco FFmpeg 8.1.2, LGPL prebuilt) + OkHttp ranged I/O + a Kotlin fail-closed audio pipeline + frames drawn into Compose.**

- Same Maven artifacts on all four targets: Windows x64, Linux x64, macOS x64 and arm64. That matters because macOS can only be checked in CI.
- No custom FFmpeg or mpv build.
- No localhost bridge: FFmpeg reads through a Kotlin `InputStream`, so SABR segments (if ever needed) can be fed the same way.

## Gates

| # | Gate | Result |
|---|---|---|
| 1 | Shared controls draw over video | **Pass by construction.** Frames become a Skia `Bitmap` drawn by a Compose `Canvas`; controls are ordinary composables above it. Heavyweight embedding (vlcj component, mpv window handle, `SwingPanel`) can't sit under Compose content without experimental interop. Upload (`installPixels`) 1.0–1.8 ms per 1080p frame. *Not seen by eye (WSLg can't screenshot).* |
| 2 | Fail-closed, bit-exact at the sink | **Pass.** `AudioPipelineTest` records every sample the sink would play. These cases are all silent and set Overload Mute: DSP throws, native library missing, DSP stalled. With Music Removal off, audio passes unchanged. Turning it on drops queued raw audio (pipeline + sink). Opt-out is taken from the item decoded, not UI state. The switch is pushed (`setMusicRemoval`), not polled, and at most 500 ms waits between the DSP and the sink, so turning it on skips at most that plus the sink's buffer (an unpaced decoder test checks the bound). Deliberate breaks (fail-open, unbounded buffer, delay always applied) each failed their test. |
| 3 | Clock runs under Overload Mute | **Pass.** When the decoder is ahead but the DSP is late, the writer emits silence and records a debt, so the clock keeps running. The owed frames are dropped when the DSP catches up, and total output stays aligned to the source (±1 period). When the decoder starves (network), the clock pauses instead. The DSP delay is subtracted only while processed audio plays, tracked per sink segment, so Channel Opt-Out items and Music Removal off have no offset (tested). |
| 4 | Throughput ≥1.5× | **Pass here.** Decode + BGRA conversion: AVC 1080p24 26.6×, VP9 1080p60 7.8×, VP9 2160p60 3.05×, AV1 1080p60 2.34×. Audio decode + DSP: 31.9×. With 1080p60 playing and Music Removal on, no silence was inserted. Low-end CPUs will be slower: default to ≤1080p and AVC/VP9. |
| 5 | Sync | **DSP delay measured 65 ms** by cross-correlating speech in and out (two videos); the engine reports 64 ms. While audio is processed, the clock subtracts the reported latency, leaving ~1 ms. Video-vs-device sync needs a real audio device: hand test on Windows/Linux with `sync-test.mp4` (flash + 50 ms beep each second). |
| 6 | Network path | **FFmpeg's own HTTP client fails.** Even with the right client user agent it couldn't read 60 MB in 150 s (probably YouTube throttling a single open-ended request; inferred, not shown). **OkHttp ranged I/O passes:** 60 MB at 8.9 MB/s, seeks 270–850 ms including decoding to the next keyframe. It also keeps 403/410 recovery in Kotlin, where `PlaybackStreamResolver` can be reused. Streams must be fetched with the **user agent of the client NewPipe used** (here a visionOS client), as `getStreamTransportContext().userAgent` already provides. |
| 7 | Natives and size | FFmpeg natives per OS: 19 MB (macOS arm64) to 29 MB (Windows). Windows fat jar with Compose + FFmpeg + models: 78 MB. OSV: no advisories for `javacv`/`javacpp`/`ffmpeg` 1.5.14, but OSV's Maven data doesn't carry FFmpeg's own C CVEs, so track FFmpeg releases deliberately. JavaCPP extracts natives to a user cache by default; the packaged app should pre-extract them into the app image (signed with the bundle on macOS). |

Presentation rate: 1080p24 showed a steady 24 fps. 1080p60 showed ~34 fps here, with the rest dropped as late, while decode ran at 26×. That looks like WSLg's software compositor without GL. Judge real 60 fps presentation on a machine with a GPU.

## Bugs the spike found (now designed out)

- **Item boundary vs switch flip.** Moving from an opted-out item to a normal one went through the same flush as turning Music Removal on, which cut off the opted-out video's tail. Only a global off→on flip flushes; an item boundary just resets the DSP (fade-in).
- **`skip(Long.MAX_VALUE)` overflow.** JavaCV measures stream size this way; an unsaturated add looped forever inside `avformat_open_input`.
- **Unbounded buffer.** The worker pushed every DSP/raw chunk into a growing array, so with decode at ~400× the pipeline held minutes of audio. Turning Music Removal on then skipped 4.7 s of a 10 s clip (measured) and memory grew with the video. Now bounded at 500 ms with back-pressure to the decoder.
- **Latency correction never turned off.** The clock subtracted 64 ms even for raw audio (Music Removal off, opted-out channels): a constant A/V offset. Now per segment.
- **`imageStride` is in bytes** for a BGRA `ByteBuffer`, not pixels.

## Design carried into plan 034

- **Order like Android:** decode → Music Removal (source rate, at up to 1.5× realtime) → time-stretch (`atempo`) → sink. The sink format is fixed (48 kHz stereo). The DSP outputs any rate and channel count, so toggling Music Removal never reopens the device.
- **`AudioPipeline` as the only path to the sink:**
  - the worker decides raw vs DSP per chunk (item opt-out captured at decode, global switch read live)
  - a generation counter plus one lock guard flushes
  - the writer emits silence with debt when the DSP is late and pauses when the decoder starves
- **Clock:** `played + skipped − delay of the segment playing`. Video shows the newest frame that is due and drops the rest. This holds only at 1×: once time-stretch sits after the DSP, the clock must accumulate source time per segment at its speed.

## Not covered by the spike

- **Time-stretch** (`atempo` after the DSP) and the **1.5× cap** with Music Removal on: the pipeline always runs at 1.0×. Plan 033 task 4's "2× → capped at 1.5×" break is not tested here; it moves to plan 034's gates.
- 60 fps presentation on a GPU, A/V sync on a real audio device, and macOS (CI only).
- **Shared code moves:** `NativeMusicRemovalEngine` and its bridge leave `:app` for a shared JVM/Android module. The JNI symbols bind to `com.github.libretube.player.NativeMusicRemovalBridge`, so the class keeps that name.
- **Desktop natives:**
  - Windows `tubik_dsp_jni.dll` via `tools/release/build_windows_tubik_dsp_jni.ps1` (MSVC or clang-cl + Maven `onnxruntime.dll` + official win-x64 zip for `onnxruntime.lib`); CI runs it best-effort until a Windows runner validates the link
  - Linux/macOS use the existing `buildHostTubikDspJni` path
  - JavaCPP/FFmpeg platform jars are pre-extracted into `appResourcesRootDir/<os>/javacpp-cache/`
  - without the library, Music Removal fails closed (silent + Overload Mute), as on Android

## Alternatives

- **libmpv + custom `libavfilter` filter (current ADR-0004/0005).** Rejected:
  - custom FFmpeg and mpv builds on four targets, three of them macOS/Windows that can't be hand-tested here
  - mpv's render API needs GL interop with Skia, or a native window that can't sit under Compose controls
  - fail-closed would depend on the filter being configured, not on structure
- **libvlc via vlcj with audio callbacks.** Not prototyped: JavaCV passed every gate. It would also need VLC bundled per OS (no Maven natives, about 100 MB, macOS bundling and signing work), and video would still have to be copied into Compose.

## Proposed ADR amendments (one decision, with spike 032)

- **ADR-0004, desktop host:** replace "pairs with `libmpv` via a built-in FFmpeg `libavfilter` linked against `tubik-dsp`" with: "JavaCV/FFmpeg decodes; decoded PCM goes through `tubik-dsp` over the existing JNI bridge inside a Kotlin pipeline whose only sink is the DSP output (or silence), compensating the 64 ms latency in the video clock."
- **ADR-0005, desktop shell:**
  - "`libmpv` + `libavfilter`" → "JavaCV/FFmpeg with OkHttp ranged I/O, frames drawn in Compose"
  - "localhost SABR bridge" → "not needed; desktop plays token-free adaptive streams, and SABR segments could feed the same `InputStream` seam"
  - "hidden OS WebView for `WebPoTokenSession`" → "deferred behind a CI canary; OS WebView is the fallback" (spike 032)

## Hand test (Windows/Linux)

See `spikes/033-playback/README.md`.
