# Plan 048 — Preserve Android audio duration and verify A/V sync across platforms

P1 · Large · High playback risk · Planned 2026-12-16 against `387938258`. Builds on 013, 037 and 039.

## Handoff

Read AGENTS.md, GLOSSARY.md, ADR 0002 and this plan first. Compare the current tree with the baseline in app, core-player, desktopApp and native/tubik-dsp. Recheck any changed assumptions. Deliver the numbered steps in order as independently reviewable changes. Keep Phase 1 releasable while gathering Phase 2 device evidence. Record commands, results and remaining uncertainties in the handoff. Update the index when verified.

**Report.** On Android, speakers' lips sometimes appear 1–3 seconds behind their voices. Seeking either direction restores sync. We have no affected-device trace yet. A seek resets several clocks, queues and decoders, so that observation alone cannot isolate the cause.

**Confirmed defect.** In app's `player/MusicRemovalAudioProcessor.kt`, queueInput advances the input position on a failed offer. Later speech can then occupy an earlier output position. The unit test named `ring-buffer backpressure drops overflow without blocking caller thread` currently requires this behaviour. `helpers/PlayerFactory.kt` sets outputWaitTimeoutMs to zero. Reproduce with that production setting. A zero wait is compatible with correct flow control.

**Scope.** Keep Media3, FFmpeg, FastEnhancer, the Tiny fallback, speech-only policy, Channel Opt-Out, Overload Mute, Preferred Speed and existing privacy protections. No model changes, transport rewrite, new UI, hidden seeks or global audio offset. Desktop has its own clock and silence accounting. Android's queue fix will not automatically change desktop behaviour.

## Contract and measurement

- Count one sample across all channels as one frame. Track source frames accepted, output frames produced and delivered, silence, and discarded stale work separately per continuous stream generation. Retried input counts once. A seek or stream replacement abandons the previous generation deliberately.
- For constant rates before time stretching, expected output frames equal cumulative accepted source frames × output rate / input rate. Use Long arithmetic with carried remainder or equivalent cumulative conversion. Test with different chunk boundaries. Never round each buffer independently. For rate changes close the old segment and convert durations using each segment's own rate.
- In flight, account for resampler state, incomplete hops, lookahead, worker and queue occupancy. Compare completed durations after draining, with explicit handling of measured startup delay and tail padding. Require zero missing or duplicated source intervals and at most one frame of rational rounding per continuous rate segment. Document native padding separately. Verify marker positions too, since equal totals can hide an omission followed by duplication.
- Keep media time separate from device time. Apply speed once at the actual stretch boundary. Exclude intentional skips from continuity assertions and record them separately. Only processed speech or silence may be audible while Music Removal applies.
- Use positive offset for audio leading video. For paired recording markers compute video display time minus audible speech time. Keep this separate from internal clock estimates. A fixed model delay, queue residence time and growing drift require different remedies.

## Phase 1 — Preserve media time

### 1. Demonstrate the Android failure before fixing it

In `app/src/test/java/com/github/libretube/player/MusicRemovalAudioProcessorTest.kt` replace the overflow expectation with a deterministic contract test.

1. Use a latch-controlled fake engine, four slots, zero wait, 16 kHz mono and uniquely numbered PCM blocks. Hold the first processing call. Fill the ring until an offer cannot succeed. Check the caller returns promptly without releasing the latch and leaves the rejected bytes unread. Bound all waits and release the latch in finally.
2. Also pass one buffer larger than the available slots. Check that only the accepted prefix advances the position. Release the worker, alternate draining output and retrying the same remainder, then queue end of stream (EOS) once all input is consumed. Drain until ended with a deadline. Compare the complete ordered payload with the expected transformed blocks.
3. Run the focused Android command below before editing production code. Save the failing position or sequence assertion. The old test passing only established that drops occur under artificial pressure.
4. Add repeated saturation totalling at least three seconds of rejected attempts using simulated PCM. Repeat with a slow consumer, a full output ring, EOS waiting for a slot and flush while the worker is blocked. Verify progress after release, no stale bytes, no early EOS and no stale overload notifications.

### 2. Implement nonblocking backpressure on Android

- In queueInput, break on failed offer. Let successful offers advance the position. Keep the wake-up for any accepted prefix even when the last offer fails. Preserve frame alignment and the disabled fast path. Replace droppedInputHops and its test references with meaningful pressure measurements. Repeated retries of one buffer are never lost media.
- Audit `NativePcmWorker.kt`, getOutput, offerEndOfStreamMarker, isEnded, onFlush and onReset together. Preserve single-producer/single-consumer ownership, worker exclusion, generation checks and the existing JNI close protections. Wake the worker when output space opens. Ensure a full queue cannot prevent seek, shutdown or EOS delivery.
- Exercise the pinned Media3 audio processing chain with the real processor and fake engine. Verify the chain retries partial input, polls asynchronous output even at EOS, and yields on zero progress. Include speed processing and Skip Silence. Detect busy loops with bounded call counts and deadlines. If integration stalls, trace the sink scheduling before changing waits. Never block the renderer waiting indefinitely for inference.
- Confirm downstream consumption resumes after a finite stall. During a persistent stall surface a bounded failure or controlled rebuffer through the player lifecycle. Never run a second worker against a handle still in use. An increase in queue size alone does not satisfy this step.

Reference the [Media3 AudioProcessor contract](https://developer.android.com/reference/androidx/media3/common/audio/AudioProcessor) for buffer ownership and partial consumption.

### 3. Preserve duration on engine failures

Inspect `core-player/.../player/NativeMusicRemovalEngine.kt`, the JNI bridge, `native/tubik-dsp/src/{dsp_api,music_removal_engine}.cpp` and both callers. Trace configure, process, reset and drain. Record the actual units of latencySamples and what the native drain includes.

- A missing handle and a negative native process result currently both yield zero frames. Distinguish known failure from valid buffering via an explicit result state or equivalent contract. Cover fake engines and both platform adapters. Keep normal native muted hops that already contain silence intact.
- On confirmed failure, reconcile accepted but unrepresented media for this generation. Emit only the owed duration as silence in negotiated output format, carrying resampling remainder and respecting slot capacity. Reset or invalidate any failed pending work before it can replay. Bound pending work by counters and existing buffers. Preserve overload reporting and fade back into processed speech. Do not infer failure from a single empty output or from the mute flag alone.
- Test missing model, native error after partial output, warm-up, zero followed by valid output, fallback, recovery, and failure during drain. Assert no unprocessed sentinel samples escape. If a stage cannot safely recover, remain muted or pause with an explicit playback error.
- Add shared pure frame conversion and duration tests in core-player where both adapters need the same arithmetic. Keep renderer state, thread coordination and sink policy local. Use native tests for hop, resampler and drain contracts. Cover 44.1 and 48 kHz stereo to 16 kHz mono, 16 kHz identity, float and PCM16, uneven final chunks and short clips. Verify the existing native latency drain test still exercises the real library.

### 4. Verify desktop independently

In `desktopApp/.../desktop/player/AudioPipeline.kt` trace fillSilencePeriodLocked, debtFrames, segment speed, clockFrames, writeLoop and flushForSeek. In DesktopPlayer.kt follow clockFrames through pickDue. Extend `AudioPipelineTest.kt` with a controllable sink and fake engine.

- Stall processing mid-speech and then resume. Verify each interval covered by silence is retired once when late audio arrives. Distinguish decoder starvation, where the clock should pause. Check the next non-silent marker against the video clock.
- Test a seek with outstanding debt and an in-flight write, speed changes across queued segments, enabling removal with raw frames queued, stalled device playhead and EOS with a partial period. Verify stale debt and DSP delay never carry into the next item. Respect existing switch semantics and bounded intentional skips.
- Verify shared failure handling cannot double-fill silence on desktop. Keep existing desktop scheduling if tests pass. Fix demonstrated discrepancies in a separate change with a failing regression test.

**Phase 1 exit.** Ordered PCM survives saturation, verified failures preserve elapsed duration, disabled playback passes through unchanged, both platforms drain and seek cleanly, and required gates pass. Report the device symptom as unverified until measured.

## Phase 2 — Measure sync and tune playback

### 5. Add bounded diagnostics before tuning

Use local debug snapshots with a fixed-size history and a monotonic clock. Sample around once per second plus transitions. Avoid hot-path allocation, per-buffer logging, network uploads, content identifiers, URLs and captured user audio. Export only synthetic fixture results. Release builds should incur negligible overhead.

| Signal | Collection point and interpretation |
|---|---|
| Generation, elapsed time, mode, speed, rates, route, seek, rebuffer and stream switch | Correlate transitions across threads using one session-relative time base |
| Accepted and delivered frames, queue duration and high water, pressure episodes, silence and pending debt | Processor, worker and desktop pipeline. Derive duration from actual frame counts in each queue |
| Model, latency, inference p50/p95/p99, overload and fallback | Aggregate off the audio thread. Compare processing time with the audio duration available at effective speed |
| Android video PTS, scheduled release time, dropped frames, audio underruns and discontinuities | Use supported Media3 frame metadata and analytics callbacks. Preserve existing listeners and unregister on release |
| Desktop audio playhead, queued frames, write-derived clock, selected video PTS and presentation time | Sample AudioPipeline, PcmSink and DesktopPlayer at frame selection and presentation |

Map PTS into the same stream period and evaluate clocks at the same instant. Mark unavailable estimates as unknown. Media3 currentPosition alone cannot reveal speech missing inside PCM. Scheduled frame release is a proxy for display. Never infer actual lip sync from queue depth alone.

### 6. Build a repeatable A/V benchmark

1. Add a reproducible local fixture generator and scorer under tools with usage instructions. Use owned or generated speech syllables that survive the voice gate, with a matching visual flash and visible sequence number every few seconds. Include speech alone, speech over music and pauses. Provide a short smoke mode and 30–60 minute mode. Generate locally and keep large binaries out of Git.
2. Verify the encoded fixture's decoded marker alignment independently. Include reference scoring tests with known positive and negative offsets, missing markers and a deliberate step in drift. Match by sequence and report unmatched markers and mute duration so silence cannot yield a passing score.
3. Run a fast simulated 60-minute frame-accounting test with seeded chunk sizes and stalls in CI. Keep real-time device runs separate. Use a local file first, then identical content via controlled streaming with throttling and interruption. Finally replay a reported affected stream if available.
4. Capture actual speaker and display output together using a calibrated external recording or equivalent measured setup. Cross-correlate speech markers and detect flashes. Document capture granularity, route latency and uncertainty. For Bluetooth use the actual output device. Report raw values and the removal-off baseline separately.
5. Save a results table with build, device, OS, route, input format, speed, mode, event, marker count, missing markers, signed median, absolute p95 and worst offset, first-to-last drift, recovery time, underruns and muted duration. Compare baseline and candidate with the same fixture and route.

Minimum matrix, with targeted combinations rather than a full Cartesian product:

- Android affected device when available plus a midrange device such as Galaxy A56. Desktop on Windows and one other supported OS. Built-in output first, then Bluetooth and a route change.
- Run 30 minutes at 1× with removal on and off on each available platform. Run a 60-minute stress case with removal enabled, repeated slowdowns and speed changes including 1.5×. Include a fallback transition and thermal steady state.
- Short scenarios cover forward/backward seek, pause/resume, quality and track switches, rebuffer, next item, Channel Opt-Out, toggling removal, Skip Silence on/off where supported and end of stream. Use a speech-only control for intentional silence skipping. Check video decoder drops independently.

### 7. Make measured corrections

| Observation | Action |
|---|---|
| Drift tracks missing source frames | Reopen Phase 1 and locate the first accounting discrepancy |
| Stable delay only with processing enabled | Measure model, gate and resampler delay. Confirm whether startup padding and drained tail already compensate it. Correct exactly once in the relevant adapter |
| Video falls behind with intact audio | Inspect frame release lateness, decoder pressure, resolution changes and rendering stalls |
| Offset starts at a stream boundary | Inspect timestamp mapping, generation reset and queued prior output across that event |
| Pressure without frame loss | Compare CPU, underruns, rebuffer duration and speech availability before tuning |

For Android compare the current 500–1500 ms AudioTrack configuration with Media3 defaults. Separately test input budgets of 250 and 500 ms and output reserves of 100 and 250 ms, using actual frames with a hard memory cap. Change one variable at a time. Ensure the smallest budget can accommodate model warm-up and forward progress. Retain current defaults unless measurements improve without regressions. Consider bounded adaptation only if fixed budgets demonstrably fail across devices. Test desktop sink settings separately.

For a proven constant DSP delay, test trimming measured startup padding and retaining corresponding real speech from the drain, or use a supported clock mapping. Verify first and last words, short clips, seeks, toggles and speed changes. Desktop already subtracts delay for processed segments. Never apply a second correction or assume a universal 64 ms offset.

### 8. Evaluate recovery only after prevention

Start with observation only. Replay synthetic traces through a pure detector. Ignore startup, pause, seek, rebuffer, intentional skips, stale generations, route changes and invalid clocks until stable again. As a trial, flag a same-sign offset above 250 ms for three consecutive one-second observations. Reset with hysteresis below 80 ms. Test spikes, sign reversals and resets.

If independent measurements confirm persistent residual drift and identify a safe platform mechanism, evaluate one bounded realignment behind a disabled debug switch. Verify position, captions, speed, queue, removal policy and absence of loops. Cancel on user action or generation change. Without reliable evidence keep recovery disabled and document the residual issue. Do not ship periodic seeking, silent content skips or unrequested speed changes.

## Acceptance and verification

Proposed device targets for built-in output, measured after stable playback resumes:

- At 1×, absolute p95 offset ≤50 ms. At 1.5× and within two seconds after a completed seek or rebuffer, target ≤80 ms. Report all outliers and capture uncertainty.
- Over 30 minutes the first and last stable minute medians differ by ≤20 ms with no sustained trend. No recurring 1–3 second lead. Report route-specific limits separately. Missing evidence is pending verification.
- No new unprocessed leakage, deadlock, busy retry, unbounded memory, repeated resets or sustained increase in underruns, mute time or stalls compared with baseline. Keep raw results alongside conclusions.

Run focused checks during development. From repository root:

```sh
./gradlew --console=plain :app:testDebugUnitTest --tests '*MusicRemovalAudioProcessorTest*'
./gradlew --console=plain :core-player:jvmTest
./gradlew --console=plain :desktopApp:jvmTest --tests '*AudioPipelineTest*'
./gradlew --console=plain :desktopApp:jvmTest
```

Include exact invocations for the new chain tests, native checks, scorer tests and device benchmark in the handoff. Run the mandatory gates in order for each releasable phase:

```sh
./tools/quality/gate.sh fast
./tools/quality/gate.sh full
```

Follow AGENTS.md for failures. Never weaken baselines to accept drift. If hardware is unavailable, finish deterministic work, list outstanding device runs and leave validation open. If raw audio leaks, worker ownership becomes ambiguous or accounting cannot explain a correction, withhold that change and report the failing trace. Keep independent fixes and tests. Roll back tuning independently of the frame-preservation fix.
