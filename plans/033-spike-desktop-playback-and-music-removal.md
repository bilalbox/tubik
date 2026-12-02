# Plan 033: Spike: Desktop playback engine with fail-closed Music Removal and SABR

> **Executor instructions**: Spike. Findings go in `docs/design/desktop-playback.md`, throwaway code in
> `spikes/033-playback/`. If the recommendation differs from ADR-0004/0005 (`libmpv` + `libavfilter`),
> draft an ADR amendment for the user to accept. Do not change ADRs or production code yourself.

## Status

- **Priority**: P1
- **Effort**: M–L
- **Risk**: MEDIUM
- **Depends on**: 030, and 032 (which clients and formats are reachable)
- **Category**: spike
- **Planned at**: commit `9eeb34476`, 2026-12-02

## Question

What desktop player can:
- (a) render video inside the Compose window
- (b) play SABR, DASH and HLS from `PlaybackStreamResolver`
- (c) route **all** audio through `native/tubik-dsp`, so that **Music Removal** keeps ADR-0002's invariants: 16 kHz mono speech, 64 ms latency compensated against video, ≤1.5× speed, **Overload Mute** on failure, and fade-in from silence
- (d) ship on Windows x64, Linux x64, and macOS arm64 + x64

What is the cheapest way to build it from CI?

## Invariant to preserve (non-negotiable)

Fail-closed: when **Music Removal** is on and processing can't keep up or the model fails to load, no unprocessed audio may reach the speakers. Prefer designs where this holds by structure: the only audio sink is fed by the DSP output.

## Candidates

1. **libmpv + custom `libavfilter` filter linked to tubik-dsp** (current ADR):
   - needs custom FFmpeg and mpv builds per OS and architecture
   - fail-closed only if the filter is mandatory in `af`
   - embedding mpv's render API into Compose (OpenGL interop with Skia, or SwingPanel)
2. **libvlc via vlcj with audio callbacks**:
   - `libvlc_audio_set_callbacks` hands decoded PCM to the JVM; the app runs tubik-dsp through JNI and plays the output via `javax.sound` or a miniaudio shim
   - fail-closed by structure; video delayed with `libvlc_video_set_delay`/`setSpuDelay` equivalents, or audio delay compensation
   - check: bundle size (~80–120 MB per OS), whether VLC can read SABR (needs a local bridge), and video embedding (`CallbackVideoSurface` into a Compose `ImageBitmap`, versus a heavyweight `SwingPanel`)
3. **FFmpeg via JavaCV / bytedeco** (prebuilt natives for all targets):
   - Tubik feeds segments itself, so SABR is native: reuse the core-youtube SABR client, with no localhost bridge
   - decode in the app; audio → tubik-dsp → sink; video frames → Skia
   - fail-closed by structure, full control over A/V sync
   - check: the cost of writing a clock, seeking, buffering and hardware decode; frame-upload cost for 1080p60 into Skia; and JavaCV jar size per platform

## Tasks

1. Build `tubik_dsp` plus `tubik_dsp_jni.cpp` for the host JDK on Linux, linking the desktop ONNX Runtime (Maven `com.microsoft.onnxruntime:onnxruntime` ships natives, or use the C API tarball). Run the existing parity tests (`native/tubik-dsp/tests`) against it. Document the per-OS build: MSVC or clang-cl on Windows, universal or per-arch on macOS.
2. For candidates 2 and 3 (and 1 if time permits), prototype playing one DASH video with video in a Compose window and audio through tubik-dsp. Measure on this machine (indicative only):
   - CPU %
   - dropped frames
   - A/V offset after compensation, measured with a clap/flash test clip
   - time to first frame
   - seek latency
3. SABR: decide between "native segment feeding" (3), a localhost HTTP bridge serving reassembled DASH from `SabrClient` (1/2), or relying on non-SABR formats where available (from 032).
4. Safety breaks:
   - make the DSP throw → expect silence plus the **Overload Mute** state
   - stall the DSP thread → expect silence, not passthrough
   - set speed to 2× → expect the cap at 1.5×
5. Packaging estimate for each candidate: download size per OS, CI build time, and license (LGPL compliance for VLC and FFmpeg dynamic linking).

## Deliverable

`docs/design/desktop-playback.md` with:
- the measurements table
- the recommendation
- the SABR approach
- a draft ADR amendment, if needed

The user decides before plan 034 is written in detail.

## STOP conditions

- No candidate satisfies the fail-closed invariant by structure. Report options; do not weaken the invariant.
