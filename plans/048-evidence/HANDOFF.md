# Plan 048 handoff

Implemented on 2026-12-16 against `387938258` (working tree, not yet committed). All runs used
`JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64` on the WSL development box, which has no Android
device, no adb and no GPU. **Nothing here has been observed on a phone or on a desktop audio
device.** Every "verified" below means a JVM, native host or offline-media test; see
[Outstanding device runs](#outstanding-device-runs).

## Phase 1 — Preserve media time

### What changed and why

| Step | Change | Files |
|---|---|---|
| 1 | `queueInput` consumes only the prefix the input ring accepted, instead of advancing past a refused offer. Input pressure is counted (`InputPressureCounters`: accepted frames, refused attempts, pressure episodes, queued-slot high water), replacing `droppedInputHops`. | `MusicRemovalAudioProcessor.kt`, `InputPressureCounters.kt` |
| 2 | Media3 1.11.1 `DefaultAudioSink.processBuffers` loops until the input is consumed, the AudioTrack pushes back or the pipeline ends, so a processor that refuses input spins the playback thread (which also renders video and seeks). `MusicRemovalAudioSink` (a `ForwardingAudioSink`) declines a buffer while the ring cannot take it plus what upstream processors still hold and no output is ready; the renderer retries it later. A zero-progress `queueInput` parks at most 1 ms and the worker wakes it on each released slot. If the worker makes no progress for `stallTimeoutMs` (2 s) the processor enters a stall mute that keeps time: it bumps the generation, emits the owed output and the current input as silence, reports Overload Mute, completes end of stream at once and leaves the mute when the worker is idle again. `outputWaitTimeoutMs = 0` is unchanged. | `MusicRemovalAudioSink.kt`, `WorkerStallDetector.kt`, `WorkerRingSides.kt`, `NativePcmWorker.kt`, `PlayerFactory.kt` |
| 3 | `NativeProcessResult.failed` marks a known failure (closed handle, or native/JNI `-1`) separately from warm-up buffering. `FrameAccount` (core-player) converts cumulative source frames to output frames per generation (`floor(total × out / in)`, never per buffer). On a failure the Android worker resets the engine (its VAD gain restarts at 0, so speech fades back in), reports Overload Mute and writes exactly the owed output as silence; the failed call's output is never played. Desktop turns the whole failed chunk into silence. | `FrameAccount.kt`, `NativeMusicRemovalEngine.kt`, `NativePcmWorker.kt`, `WorkerRingSides.kt`, `AudioPipeline.kt` |
| 4 | Desktop: a `sink.write` running outside the lock could land after `flushForSeek` or `setMusicRemoval(true)`, so stale or raw audio was heard. Both now wait (at most 200 ms) for an in-flight write; if a stale write still lands it is flushed and the clock keeps continuity. The segment clock moved verbatim to `SinkTimeline.kt` (file-size limit). | `AudioPipeline.kt`, `SinkTimeline.kt` |

### Red before green

Each regression test was written and run against the unfixed code first; the failing output is
kept here:

| Evidence | What failed before the fix |
|---|---|
| [step1-red-before-fix.txt](step1-red-before-fix.txt) | 6 failures: input position advanced past refused offers; saturation never observed |
| [step2-chain-red-before-gate.txt](step2-chain-red-before-gate.txt) | 3 × `SpinDetected` after 10 001 `processBuffers` iterations through a verbatim copy of the Media3 loop |
| [step3-failure-red-before-fix.txt](step3-failure-red-before-fix.txt) | Failed-call sentinel `0x7777` (30583) audible; 51 993 vs 8 285 frames; core-player `failed` flag missing |
| [step4-desktop-red-before-fix.txt](step4-desktop-red-before-fix.txt) | Raw audio heard after enabling removal; failure sentinel heard; 960 stale frames queued after a seek |

### Tests added

| Suite | Covers |
|---|---|
| `app` `MusicRemovalAudioProcessorTest` (rewritten overflow cases) | A full ring leaves refused input unread and returns promptly; large input advances only by the accepted prefix |
| `app` `MusicRemovalBackpressureTest` (5) | 3 s of refused attempts against a paced worker; slow consumer; end of stream waiting for a slot; flush while blocked; progress after a finite stall |
| `app` `MusicRemovalSinkChainTest` (4) | Real `AudioProcessingPipeline` `[processor, SilenceSkipping, Sonic]` driven by a copy of `processBuffers`: gate declines, EOS polling, paced worker with Skip Silence and 1.5× (≤16 iterations, <50 ms per call, Sonic duration within 1 %), persistent stall mutes in time and recovers |
| `app` `MusicRemovalAudioSinkTest` (2) | The sink gate does not delegate a declined buffer; removal off delegates everything |
| `app` `MusicRemovalFailureTest` (6) | Native error mid-stream gives exact marker positions with owed silence; missing model; warm-up is not failure; drain failure; 48 kHz stereo PCM16 and 44.1 kHz stereo float durations |
| `core-player` `FrameAccountTest` (5), `NativeMusicRemovalEngineTest` (+1) | Chunk-independent conversion over 4 rate pairs; per-buffer rounding drift; owed output; overflow. Native error is a failure, warm-up is not |
| `desktopApp` `AudioPipelineSyncTest` (7) | DSP stall alignment; decoder starvation; seek and removal toggle during an in-flight write; EOS partial period; known failure is silence of exact duration; stale debt does not cross items |
| native `test_frame_contract.cpp` | Real Small + Tiny + VAD models; 48 k×2 s16, 44.1 k×2 f32, 16 k×1 s16/f32; three lengths; two uneven seeded chunkings — see below |

### Native frame contract (measured)

`latency_samples` is in model-rate (16 kHz) samples: model delay + post-filter delay + gate
lookahead hops × hop; it is 1024 with the shipped models. `process` emits whole 512-sample hops
(a muted hop is silence of the same length). The drain emits the partial hop plus
`latency_samples`; the input resampler's residual is **not** flushed. So the completed output is
`floor(N × 16000 / rate) + 1024` within one frame, identical for every chunking
([native-frame-contract.txt](native-frame-contract.txt)):

- 48 kHz and 16 kHz: error 0 in every case.
- 44.1 kHz: +1 frame in every case (rational rounding of the resampler, within the plan's one-frame limit).

**Fifo overwrite audit.** `push_out_frames` (out fifo 32 768) and
`GeometryAdaptedStage::push_fifo` overwrite their oldest frames when full. Android cannot reach
that: an input slot is at most 16 KiB and output slots hold more than one slot produces. Desktop
decoder chunks are far smaller than the fifo. The geometry-adapted stage only exists when the
fallback model's geometry differs from the primary's. Left unchanged; no test can reach it from
the adapters.

### Commands and results

```sh
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
./gradlew --console=plain :app:testDebugUnitTest --tests '*MusicRemoval*'   # all pass, repeated once with --rerun-tasks
./gradlew --console=plain :core-player:jvmTest                              # pass
./gradlew --console=plain :desktopApp:jvmTest                               # pass
./tools/quality/kotlin-android/native-dsp-check.sh --host-only              # pass (ASan/UBSan + zero-alloc)
build/native-dsp-check/<hash>/build-asan/tubik_dsp_tests native/tubik-dsp/tests/fixtures app/src/main/assets
./tools/quality/gate.sh fast                                                # ok
./tools/quality/gate.sh full                                                # ok — phase1-gate-full.txt
```

### Remaining uncertainty after Phase 1

- **The reported 1–3 s lead is not reproduced on a device.** Dropping input when the ring
  overflowed is a confirmed defect that produces exactly that symptom (later speech plays earlier,
  and a seek resets it), but no affected-device trace exists. It may not be the only cause.
- The gate's threshold (ring room for the buffer plus the upstream remainder) is derived from the
  Media3 1.11.1 source. A Media3 upgrade that changes `processBuffers` must re-run
  `MusicRemovalSinkChainTest`, which copies that loop.
- The 2 s stall timeout and the 1 ms park were chosen, not measured. On a slow device a long
  model warm-up must not trip the stall mute; this needs the device run below.
- Desktop's 200 ms bounded wait assumes a sink write never blocks longer; a longer write falls
  back to flushing the stale write after it lands (tested), at the cost of a brief clock jump.

**Found later by the step 6.3 long-run test and fixed:** the step 3 worker read `inSlot.frames`
and `inSlot.enabled` after releasing the slot, so under load the duration owed after a failure
could be wrong (too much or too little silence). The worker now reads the slot before releasing
it ([step6-longrun-red-before-fix.txt](step6-longrun-red-before-fix.txt)). Phase 1's gates were
re-run after the fix (see Phase 2 commands).

**Engine exceptions (fixed after review, requested by the user):** an engine that *throws*
instead of returning a failure used to kill the worker thread, and every `queueInput` restarted
it on the same slot; an engine that always threw never reached end of stream
([engine-throw-red-before-fix.txt](engine-throw-red-before-fix.txt)). `FailClosedEngine` now
turns any throw into the known-failure result, so it is answered like a native error: silence of
the owed duration, Overload Mute and a reset, on the same worker. Tests:
`MusicRemovalFailureTest` (a throw mid-stream gives the exact marker layout of a native error;
an always-throwing engine keeps time with silence on one worker, well under the stall timeout).

## Phase 2 — Measure sync (deterministic parts only)

### Step 5 — bounded diagnostics

| Row of the plan's table | Status |
|---|---|
| Generation, elapsed time, mode, speed, rates | Done: `SyncTrace` (core-player) — preallocated primitive arrays, 600 snapshots, monotonic clock relative to creation, periodic samples limited to 1 Hz, transitions (flush, stall mute/clear, failure, Overload Mute, end of stream) always recorded, `UNKNOWN` for unavailable values. Recording allocates nothing (measured with `ThreadMXBean.getThreadAllocatedBytes` over 1 M records: < 4 KiB). |
| Accepted and delivered frames, queue duration and high water, pressure episodes, silence and pending debt | Done on Android (processor account, ring frame counts, `InputPressureCounters`, stall and failure silence) and desktop (FIFO, sink queue, played frames, write-derived clock, silence, debt). |
| Model, latency, inference p50/p95/p99, overload, fallback | Done: `RealTimeFactorHistogram` — fixed power-of-two buckets of processing time ÷ media duration at the effective speed, atomic increments on the worker thread, no sorting. Latency, Overload Mute and fallback are flags/fields. |
| Android video PTS, scheduled release, dropped frames, underruns, discontinuities | **Not implemented.** Hook points: `ExoPlayer.setVideoFrameMetadataListener` (`onVideoFrameAboutToBeRendered(presentationTimeUs, releaseTimeNs, …)`) and an `AnalyticsListener` (`onAudioUnderrun`, `onDroppedVideoFrames`, `onPositionDiscontinuity`) added in `PlayerFactory.createPlayer` and removed on release. Not wired because no JVM test here can drive a real ExoPlayer video pipeline, and the plan forbids changing listener lifecycles untested. |
| Desktop video PTS and presentation time | **Not implemented** (audio half done). Hook point: `DesktopPlayer.presentOnce()`, which already reads `pipeline.clockFrames()` when it selects a frame. |

Enabling: Android debug builds create the trace in `PlayerFactory` and log it with tag
`SyncTrace` when the player's audio processor is reset; release builds pass `null` (one null
check per buffer). Desktop: `-Dtubik.syncTrace=true` prints each item's trace to stderr when its
pipeline closes. Nothing leaves the device; no content IDs, URLs or audio are recorded.

### Step 6 — benchmark tooling ([tools/av-sync/README.md](../../tools/av-sync/README.md))

- **Generator** (`avsync_fixture.py`): seeded irregular markers (5–8 s), flash + sequence number +
  syllable on the same frame, speech / speech over music / pauses, smoke (60 s) and long modes.
  Two generator defects were found by checking and fixed: the onset of a fading syllable depends
  on the detector threshold (~10–19 ms), now a steep high-frequency onset; and switching the music
  on and off made clicks that read as syllables, now 1 s per-sample fades.
- **Independent check** (`avsync_verify.py`, raw PCM and gray pixels, not the scorer's filters):
  smoke and 30-minute fixtures **ALIGNED** — every flash on its frame, every onset within
  +0.35…+0.90 ms ([step6-fixture-offline.txt](step6-fixture-offline.txt)).
- **Scorer** (`avsync_core.py`, `avsync_score.py`): 17 reference tests — positive/negative
  offsets, the 3 s lead, a 1.5 s mid-run step, slow drift, missing markers by sequence, spurious
  events, silence never passing, captures starting 600 s and 1234.5 s into the fixture, parsers.
  End to end on real media: +80 ms and −120 ms shifted captures read +79.4 and −120.6 ms; a
  5-minute capture cut from 10 minutes into the 30-minute fixture matched 37/37 at −0.9 ms. A
  capture spanning a seek must be scored per segment. Tests run in the gate
  (`run-release-python-tests.sh`).
- **Through the real models offline** (`avsync_mr_offline.py`, 30-minute fixture, FastEnhancer-S
  + Silero VAD, nothing compensated):
  - all **221/221 markers survive** the voice gate (98 speech, 93 over music, 30 after pauses);
  - median **−65.2 ms**: the 1024-sample (64 ms) DSP delay;
  - 30 markers read up to 43 ms later still (worst −108.5 ms), 24 of them over music and 6 in
    speech. The cause is **not isolated** (the enhancer reshaping the onset or the VAD gate's
    fade-in are both plausible); the stream delay itself is exactly 1024 samples (native frame
    contract). This bias alone takes most of the 50 ms |p95| budget with removal on, so compare
    removal-on device results against this offline reference and lead with the median.
- **Simulated hour** (`MusicRemovalLongRunAccountingTest`, in CI, ~0.75 s): 57.6 M frames,
  seeded chunks up to 12 000 frames, consumer pauses, 5 ms engine stalls every 997 calls and one
  known failure; every output frame is checked at its position as it arrives.

### Step 7 — measured corrections: none made

No tuning without device measurements. The one concrete prediction from this work:

> **Android plays processed speech ≈64 ms behind the picture** (median −65 ms offline). This is
> pre-existing behaviour, predicted here, not introduced by this change. Android
> has no DSP-latency compensation; Media3 positions audio by frames written, and processed frame
> *n* carries source frame *n* − 1024 at 16 kHz. Desktop subtracts the delay (`SinkTimeline`). If
> device captures confirm a removal-only constant lag of this size, correct it exactly once in the
> Android adapter (plan step 7, row 2), e.g. by trimming the startup padding and keeping the
> drained tail, and verify first/last words, seeks, toggles and speed changes.

### Step 8 — recovery: observation-only detector

`SyncDriftDetector` (core-player): flags ≥ 3 consecutive same-sign one-second observations beyond
250 ms, clears below 80 ms, ignores two observations after startup, pause, seek, rebuffer,
intentional skip, generation change, route change or an invalid clock. 11 tests on synthetic
traces (spikes, sign reversals, exactly 250 ms, hysteresis, settling, stale generations). **Not
wired to anything; recovery stays disabled.** Nothing measures a real lip-sync offset at runtime
yet (see step 5's missing video rows), and the plan requires device evidence first.

## Outstanding device runs

None of these can run on the development box. Results go in a table with build, device, OS,
route, input format, speed, mode, event, marker count, missing markers, signed median, |p95|,
worst, drift, recovery time, underruns and muted duration.

1. **Reproduce the report** on an affected Android device with a build from before this change
   (with removal on), then with this change: 30 min, 1×, local file, then the same content
   streamed with throttling and interruptions. Expect the old build to show the 1–3 s lead after
   input-ring pressure; the new one should show none. This is the only direct evidence for the
   Phase 1 fix.
2. **Baseline matrix** (plan step 6, minimum matrix): affected device + Galaxy A56-class; removal
   on/off; built-in speaker, Bluetooth, route change; 30 min at 1×; 60 min stress with slowdowns
   and 1.5×; fallback transition; thermal steady state; short scenarios (seeks both ways,
   pause/resume, quality/track switch, rebuffer, next item, Channel Opt-Out, toggling removal, Skip
   Silence, end of stream).
3. **Desktop** Windows and Linux (the user can test these), macOS via CI only: same 30-minute
   fixture, removal on/off.
4. **Confirm the ~64 ms Android lag** with removal on vs off on the same route before any step 7
   correction.
5. **Stall mute on slow devices:** confirm the 2 s stall timeout never trips during model
   warm-up or thermal throttling (watch `STALL_MUTE` in the debug trace).
6. **Step 7 tuning comparisons** (one variable at a time): AudioTrack 500–1500 ms vs Media3
   defaults; input budgets 250/500 ms; output reserves 100/250 ms; desktop sink settings.

### Commands (Phase 2)

```sh
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
./gradlew --console=plain :app:testDebugUnitTest --tests '*MusicRemoval*'          # incl. LongRun and SyncTrace tests
./gradlew --console=plain :core-player:jvmTest                                       # incl. SyncTrace, SyncDriftDetector
./gradlew --console=plain :desktopApp:jvmTest
./tools/quality/run-release-python-tests.sh                                          # incl. tools/av-sync
python3 tools/av-sync/avsync_fixture.py --mode smoke && python3 tools/av-sync/avsync_verify.py build/av-sync/avsync_60s_seed48.mp4 build/av-sync/avsync_60s_seed48.json
python3 tools/av-sync/avsync_mr_offline.py build/av-sync/avsync_1800s_seed48.mp4 build/av-sync/avsync_1800s_seed48.json
./tools/quality/gate.sh fast && ./tools/quality/gate.sh full                         # see phase2-gate-full.txt
```

### Remaining uncertainty after Phase 2

- The scorer has not seen a real phone capture. Its tolerances (0.25 s matching, ±4 s search)
  are tested on synthetic offsets and ffmpeg-shifted media only.
- The debug trace has not run on a device. The Android dump is logged one row per `Log.d`
  call because logcat truncates long messages; that path is untested on JVM (`Log` is stubbed).
