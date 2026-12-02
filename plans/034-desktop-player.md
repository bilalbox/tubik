# Plan 034: Desktop player and Music Removal

> **Executor instructions**: as in plan 030. Commit locally after each step; never push or tag without the user's confirmation. Read [docs/design/desktop-playback.md](../docs/design/desktop-playback.md) and `spikes/033-playback/` first: this plan productionizes that spike.
>
> **Drift check (run first)**: `git diff --stat 28e789c7d..HEAD -- app/src/main/java/com/github/libretube/player app/src/main/java/com/github/libretube/ui/controllers shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/player shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/controls shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/miniplayer core-domain/src/commonMain/kotlin/com/github/libretube/domain/PlaybackPolicy.kt native/tubik-dsp`

## Status

- **Priority**: P1
- **Effort**: XL
- **Risk**: HIGH (Music Removal safety on a new host; touches the released Android player for the shared moves)
- **Depends on**: 031 (`TubikApp` and its player slot), 032, 033; ADR-0004/0005 as amended on 2026-12-02
- **Category**: architecture
- **Planned at**: commit `28e789c7d`, 2026-12-02

## Why this matters

Playback is the product. Desktop is only "faithful" if a parent can turn on **Music Removal** and be certain that no music reaches the speakers, exactly as on Android ([ADR-0002](../docs/adr/0002-mute-not-music-speech-only-removal.md)). The spike proved the parts. This plan turns them into a player that reuses the shared player UI, the shared speed rules and the shared stream logic.

## Decided inputs (do not re-litigate)

- **Engine:** JavaCV (`org.bytedeco:javacv` 1.5.14, `ffmpeg` 8.1.2-1.5.14 LGPL, per-OS classifiers) decodes. FFmpeg's own HTTP client is not used. FFmpeg reads through `RangedHttpInputStream` (OkHttp, bounded 2 MB ranges, saturating `skip`), with the **user agent of the client NewPipe used** (`getStreamTransportContext().userAgent`).
- **Streams:** token-free adaptive HTTPS streams; no PoToken and no SABR on desktop (spike 032).
- **Video:** BGRA frames in reused slots → Skia `Bitmap.installPixels` → drawn by a Compose `Canvas` under the shared controls. No `SwingPanel`, no heavyweight window.
- **Audio:** the spike's `AudioPipeline` design is the only path to the sink:
  - bounded (500 ms) buffer with back-pressure to the decoder
  - switch pushed via `setMusicRemoval`; turning it on flushes the buffer and the sink under one lock
  - Channel Opt-Out captured per chunk at decode
  - DSP failure, missing library or late DSP → silence + **Overload Mute**
  - DSP delay subtracted from the clock only while processed audio plays, per sink segment
- **Order like Android:** decode → Music Removal → time-stretch → sink (48 kHz stereo s16). The DSP must sustain the effective speed (≤1.5× with Music Removal on).

## Current state

- `:shared-ui` owns the player UI: `controls/` (`VideoControls`, `VideoControlsController`, `VideoControlsState`, `VideoControlsHost`), `miniplayer/` (`PlayerFrame`, `MiniPlayer`, `PlayerPicture`), `player/` (`PlaybackController`, `VideoOptions`, `QueueController`, sheets, `SpeedState`), and `audio/Artwork.kt`'s `OverloadMute`.
- `:app` implements them for Media3: `ui/controllers/AppPlaybackController.kt` (76), `AppVideoOptions`, `PlayerResolutionController`, `LongPressSpeed`, `PlayerVideoPage`.
- Platform-neutral player logic still in `:app/player/`:
  - `PlaybackSession.kt` (247): no Android imports
  - `PlaybackStreamResolver.kt` (226): only `androidx.media3.datasource.HttpDataSource` (403/410 classification, line ~182) and `@OptIn(UnstableApi)`
  - `NativeMusicRemovalEngine.kt` (490): `MusicRemovalProcessorEngine` interface plus the JNI engine; uses `android.util.Log`, `android.os.Build` (device label, ~line 444) and `androidx.annotation.Keep`. The JNI symbols are bound to `com.github.libretube.player.NativeMusicRemovalBridge`, so that class name and package must not change.
- `PlaybackPolicy` (`:core-domain`) holds the 1.5× cap; `SpeedState.max` already applies it in the UI.
- `:app:buildHostTubikDspJni` builds `libtubik_dsp_jni.so` + `libonnxruntime.so` for Linux/macOS hosts (used by `:app` JVM tests). There is no Windows build yet (plan 036).
- `:core-*` `commonMain` already uses `java.*` (both targets are JVM), so `ByteBuffer`-based code can live there.

## Target shape

- **New module `:core-player`** (KMP `android` + `jvm`, `quality-kit.kmp`), package `com.github.libretube.player`:
  - `PlaybackSession`, `PlaybackStreamResolver` (with an `HttpFailure` classification seam instead of Media3 types), `MusicRemovalProcessorEngine`, `NativeMusicRemovalEngine`, `NativeMusicRemovalBridge`
  - a tiny `PlatformLog` / `deviceLabel()` seam replacing `Log`/`Build`; `@Keep` handled by consumer ProGuard rules on both platforms
  - `:app` depends on it; Android behavior and the existing tests are unchanged (tests move with the code where they don't need Media3)
- **`:desktopApp` `player/` package:**
  - `RangedHttpInputStream`: from the spike, plus 403/410 → `PlaybackStreamResolver` recovery (re-resolve, reopen at the same position)
  - `AudioPipeline` + `PcmSink`/`JavaSoundSink`: from the spike, plus time-stretch after the DSP and a speed-aware clock
  - `VideoDecoder`: frame slots and the "newest due frame" picker
  - `DesktopPlayer`: owns the grabbers, threads, seek and item transitions; exposes state as Compose snapshot state
  - `DesktopPlaybackController` (`PlaybackController`), `DesktopVideoOptions` (`VideoOptions`), `DesktopVideoControlsHost`, wired into the 031 `TubikApp` player slot with `PlayerFrame`/`MiniPlayer`
  - `VideoSurface` composable: the `Canvas` from the spike
- **Natives at runtime:** load `tubik_dsp_jni` from the app image's resources dir (`compose.application.resources.dir`), falling back to `tubik.dsp.nativeDir` in development. If it fails to load, Music Removal fails closed.

## Steps (one commit each; `gate.sh fast` green after each, `full` after steps 1, 6 and 9)

1. **Create `:core-player` and move the neutral code.**
   - Move `PlaybackSession`, `PlaybackStreamResolver`, `NativeMusicRemovalEngine` (with the interface and bridge) and their non-Media3 tests.
   - Replace `HttpDataSource.InvalidResponseCodeException` with a small `HttpFailure(code: Int)` seam. `:app` maps Media3 exceptions to it in one place.
   - Replace `Log`/`Build` with `expect`-free injected seams (constructor default on Android).
   - The JVM test that uses `buildHostTubikDspJni` moves too; point its `systemProperty` at the same task.
   - Verify with the Android `NativeMusicRemovalEngineTest`, `MusicRemovalAudioProcessorTest`, `PlaybackSessionTest` and `PlaybackStreamResolverTest`, plus Android goldens unchanged.
2. **Desktop native loading.** Package the host DSP libraries into `desktopApp` resources for the current OS (Linux/macOS from `buildHostTubikDspJni`; Windows is a no-op until plan 036). Load them with an absolute path before `NativeMusicRemovalBridge` is touched. Test: with the library present, the engine reports 64 ms latency; with it absent, creating the engine fails, and the pipeline (step 3) stays silent.
3. **Audio pipeline.** Port `AudioPipeline`, `PcmSink`, `JavaSoundSink`, `PcmChunk` and all nine spike tests (`RecordingSink`, `MarkerEngine`) into `:desktopApp` `jvmTest`. Then add:
   - **time-stretch after the DSP:** FFmpeg `atempo` via JavaCV `FFmpegFrameFilter` (or Sonic ported from Media3 if `atempo` adds too much latency; measure both, pick one, record it in the commit message)
   - the speed passed to `processBuffer` is the effective speed
   - **speed-aware clock:** each sink segment records `(first sink frame, delay frames, speed)`; source position = sum of segment frames × speed − delay
   - **speed cap:** the pipeline clamps through `PlaybackPolicy.clampPlaybackSpeed(speed, musicRemovalOn)`, so no caller can exceed 1.5× with Music Removal on
4. **Network input.** Port `RangedHttpInputStream` with its tests: a fake OkHttp server (`mockwebserver`) checking range requests, `skip(Long.MAX_VALUE)` saturation, forward-skip reuse, and a 403 mid-stream that recovers through a resolver callback at the same position.
5. **Video decoding and surface.** Port the frame slots and picker as `VideoDecoder` + `VideoSurface`. Unit-test the picker (due frames shown, late frames dropped, slots returned, no allocation per frame). Add a `@Preview` of `VideoSurface` with a still frame.
6. **`DesktopPlayer`.** Item lifecycle:
   - resolve through `PlaybackStreamResolver` (quality preference, audio track, captions list)
   - start the video and audio grabbers on `RangedHttpInputStream`
   - seek: flush both, `setTimestamp`, restart the pipeline at the new source position (flush, not a Music Removal flip)
   - item transitions carry the new item's **Channel Opt-Out** into its `PcmChunk`s
   - end of item → queue next (shared `QueueController`)
   - pause/resume stop the sink and the clock without a flush

   Integration test with a local clip (generated like `sync-test.mp4`, committed small): play, seek, switch item, end of stream.
7. **Controllers and UI wiring.** Implement `DesktopPlaybackController`, `DesktopVideoOptions` (qualities, audio tracks, captions, stats; resize mode on the `Canvas`), `DesktopVideoControlsHost`. Fill the 031 `TubikApp` player slot with `PlayerFrame` (full + mini). Show the shared **Overload Mute** banner from `pipeline.overloadMuted`. Hide Screen Pin and PiP-only actions through the platform capabilities.
8. **Desktop extras.**
   - keyboard shortcuts: space, ←/→ (seek), ↑/↓ (volume), F (fullscreen), M (mute), `<`/`>` (speed through `choosePreferredSpeed`, so the cap applies)
   - real fullscreen (`WindowPlacement.Fullscreen`)
   - "PiP" = an always-on-top compact window with the mini player
   - OS media keys only if a maintained JVM library covers all three OSes cheaply; otherwise record it as deferred
9. **Captions and SponsorBlock.** Captions from the resolver drawn as a Compose overlay (WebVTT/TTML parsing shared if `:app` has it outside Media3; otherwise a small parser with tests). SponsorBlock segments skip through the shared logic.

## Gates

- **Music Removal safety breaks** (per the slice budget, each reverted after it fails its test):
  - pipeline passes raw audio on DSP failure → the silence tests fail
  - remove the buffer bound → the "skips at most the bounded buffer" test fails
  - apply the DSP delay always → the clock test fails
  - drop the speed clamp in the pipeline → a test asking for 2× with Music Removal on must see 1.5× reach the DSP and the time-stretch
  - drop the opt-out capture (use live state) → the opt-out boundary test fails
- The 1.5× cap is tested from the keyboard shortcut path as well as the UI.
- `gate.sh full` green, including new `@Preview` goldens and the coverage ratchet for `:core-player` and `:desktopApp`.
- **Release build:** play one video with Music Removal off and on from `createReleaseDistributable` output (ProGuard must keep the JavaCV/JavaCPP classes and `NativeMusicRemovalBridge`).

## Hand verification (the user, Windows and Linux; macOS via CI in plan 036)

- Linux: 1080p60 VP9 and 1080p AVC play smoothly; `sync-test.mp4` flash and beep coincide with Music Removal off and on; toggling Music Removal mid-video goes silent briefly and fades in with no jump; an opted-out channel plays unprocessed and in sync.
- Windows (no DSP library until 036): Music Removal on is silent with **Overload Mute**; everything else as on Linux.
- Seek, pause, item change, mini player, fullscreen, shortcuts.

## STOP conditions

- Any path lets raw audio reach the sink while Music Removal is on and the item is not opted out. Do not weaken the invariant; report.
- Time-stretch after the DSP can't keep the clock exact (A/V drift > 40 ms over 10 minutes at 1.5×) with either `atempo` or Sonic.
- Moving engine code to `:core-player` changes Android goldens or DSP parity tests.
- Presentation can't reach the source frame rate at 1080p60 on the user's machines with a GPU; report numbers before trying GPU upload paths.

## Out of scope

Downloads, feed refresh and app updates (035); installers, the Windows DSP build, natives in the app image for all OSes, the YouTube canary (036); hardened desktop policy storage (separate decision, ADR-0006).

## Git workflow

Branch `desktop/034-player` from master after 031 merges. One commit per step, conventional messages, ending with the Co-Authored-By line. No push or tag without confirmation.
