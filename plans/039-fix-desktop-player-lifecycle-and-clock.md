# Plan 039: Fix desktop player worker lifecycle, A/V clock speed math, seek flush, and UI-thread seeks

> **Executor instructions**: Follow this plan step by step. Run every
> verification command and confirm the expected result before moving to the
> next step. If anything in the "STOP conditions" section occurs, stop and
> report — do not improvise. When done, update the status row for this plan
> in `plans/README.md` — unless a reviewer dispatched you and told you they
> maintain the index.
>
> **Drift check (run first)**: `git diff --stat ccbaf0d1d..HEAD -- desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/AudioPipeline.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayer.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayerSupport.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopGrabbers.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayerLayer.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlaybackController.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/PcmSink.kt desktopApp/src/jvmTest/kotlin/com/github/libretube/desktop/player/`
> If any in-scope file changed since this plan was written, compare the
> "Current state" excerpts against the live code before proceeding; on a
> mismatch, treat it as a STOP condition.

## Status

- **Priority**: P1
- **Effort**: M
- **Risk**: MED
- **Depends on**: `plans/037-fix-desktop-music-removal-and-jni-close-race.md`
- **Category**: bug
- **Planned at**: commit `ccbaf0d1d`, 2026-12-13

## Why this matters

Several concurrency and A/V clock bugs in `:desktopApp`'s JavaCV/FFmpeg player cause crashes, leaked threads, frozen video, and UI freezes:
1. `AudioPipeline.sourceFramesAt()` drops retired speed segments and recalculates prior sink frames at `1.0x`, making the A/V clock jump backward on speed changes (e.g., 60 s at 1.5x jumps back 30 s, freezing video).
2. `AudioPipeline.flushForSeek()` does not clear `input`, letting up to 8 pre-seek PCM chunks play after a seek.
3. `DesktopPlayer.seekTo()` and `stopItem()` call `setTimestamp()` / `stop()` / `release()` on non-thread-safe `FFmpegFrameGrabber` instances without interrupting/joining decode workers; `waitIfPaused()` ignores `active(sid)` so pause+stop leaks daemon threads; `displayed` and `clearVideoReady()` race on `VideoFrameSlot` recycling; `startItem()` leaks pipeline/grabbers on open error.
4. `DesktopPlayerLayer.play()` launches an untracked coroutine that can hijack a newer video or play after `close()`, and SponsorBlock/playback-sheet seeks call blocking `player.seekTo()` on the Compose UI thread.
5. `VolumeGainSink.write()` allocates a new `FloatArray(n)` 50 times/sec whenever muted or below 100% volume.

## Current state

- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/AudioPipeline.kt:142-153` — `flushForSeek` does not clear `input`:
  ```kotlin
  fun flushForSeek(sourceFrames: Long) = lock.withLock {
      generation++
      fifoFrames = 0
      debtFrames = 0
      sink.flush()
      writeIndex = sink.playedFrames()
      pushIndex = writeIndex
      segments.clear()
      skippedFrames = sourceFrames - writeIndex
      lastProcessed = false
      room.signalAll()
  }
  ```
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/AudioPipeline.kt:405-417` — `sourceFramesAt` drops retired segments without accumulating their source frames:
  ```kotlin
  private fun sourceFramesAt(played: Long): Long {
      while (segments.size > 1 && segments[1].firstSinkFrame <= played) {
          segments.removeFirst()
      }
      var source = skippedFrames.toDouble()
      if (segments.isEmpty()) {
          source += played.toDouble()
      } else {
          val first = segments.first().firstSinkFrame
          if (played > 0 && first > 0) {
              source += minOf(played, first).toDouble()
          }
  ```
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayer.kt:198-215, 303-308, 446-476`:
  - `seekTo()` calls `videoGrabber?.setTimestamp(...)` and `audioGrabber?.setTimestamp(...)` and `startWorkers(sid, item)` without stopping/joining prior decode workers.
  - `startWorkers()` does not store `Thread` references.
  - `waitIfPaused()` loops `while (sink.isPaused && !closed.get())` without checking `active(sid)`.
  - `presentOnce()` (line 411) and `clearVideoReady()` (lines 439-442) mutate `displayed` without a lock.
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayerSupport.kt:133-136`:
  ```kotlin
  internal fun stopGrabbersQuietly(vararg grabbers: FFmpegFrameGrabber?) {
      runCatching { grabbers.forEach { it?.stop() } }
      runCatching { grabbers.forEach { it?.release() } }
  }
  ```
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopGrabbers.kt:41-54` — if `RangedHttpInputStream(videoEp, ...)` throws, `audioHttp` is not closed.
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayerLayer.kt:116, 227-229, 241-258`:
  - `DesktopSponsorBlock(..., seekTo = player::seekTo, ...)` and `DesktopPlaybackController.seekTo` (`DesktopPlaybackController.kt:67`) call blocking `player.seekTo` on the UI thread instead of `::seekAsync`.
  - `play(request)` calls `scope.launch { start(request) }` without cancelling any prior `playJob`.
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/PcmSink.kt:205-219` — `VolumeGainSink.write` allocates `FloatArray(n)` on every period when `muted || gain != 1f`.

## Commands you will need

| Purpose | Command | Expected on success |
|---|---|---|
| Desktop player tests | `./gradlew :desktopApp:jvmTest --tests "*player*" --no-daemon` | exit 0, all pass |
| All desktop tests | `./gradlew :desktopApp:jvmTest --no-daemon` | exit 0, all pass |
| Format fix | `./tools/quality/kotlin-android/run-format.sh --fix` | exit 0 |
| Fast gate (required) | `./tools/quality/gate.sh fast` | exit 0 |

## Scope

**In scope**:
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/AudioPipeline.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayer.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayerSupport.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopGrabbers.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayerLayer.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlaybackController.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/PcmSink.kt`
- Tests under `desktopApp/src/jvmTest/kotlin/com/github/libretube/desktop/player/`

**Out of scope**:
- Android Media3 services (`OnlinePlayerService`, `AbstractPlayerService`)
- `native/tubik-dsp/`
- `DesktopItemResolver` Allowlist check (Plan 038)

## Git workflow

- Branch: `advisor/039-fix-desktop-player-lifecycle-and-clock`
- Commit style: conventional commits, e.g. `fix(desktop): preserve AudioPipeline clock across speed changes` and `fix(desktop): synchronize FFmpeg worker lifecycle and frame pool`
- Do NOT push or open a PR unless instructed.

## Steps

### Step 1: Fix `AudioPipeline.sourceFramesAt` and `flushForSeek`

In `AudioPipeline.kt`:
1. Add `private var retiredSourceFrames = 0.0` and `private var retiredSinkFrame = 0L` (reset both to `0.0` / `0L` in `flushForSeek`, `resetForSeek`, or wherever `segments.clear()` is called).
2. In `sourceFramesAt(played)`:
   - When retiring `segments[0]` (`while (segments.size > 1 && segments[1].firstSinkFrame <= played)`), add the retired segment's duration in source frames before removing it:
     ```kotlin
     val retired = segments.removeFirst()
     val segStart = maxOf(retired.firstSinkFrame, retiredSinkFrame)
     val segEnd = segments.first().firstSinkFrame
     if (segEnd > segStart) {
         retiredSourceFrames += (segEnd - segStart) * retired.speed
     }
     retiredSinkFrame = maxOf(retiredSinkFrame, segEnd)
     ```
   - Compute `var source = skippedFrames.toDouble() + retiredSourceFrames`, and for `0 ..< firstSinkFrame` only add `minOf(played, first) - retiredSinkFrame` (when `retiredSinkFrame == 0L` and `first > 0L`) so retired frames are never double-counted.
   - Verify the math when `segments` has 1, 2, or 3+ segments and `played` crosses `segments[1].firstSinkFrame`: `sourceFramesAt(played)` must be continuous (no jump!).
3. In `flushForSeek(sourceFrames)`: add `input.clear()` inside `lock.withLock { ... }`.

**Verify**: `./gradlew :desktopApp:jvmTest --tests "*AudioPipelineTest*" --no-daemon` → exit 0.

### Step 2: Synchronize `DesktopPlayer` worker lifecycle, frame pool, and error cleanup

1. In `DesktopPlayerSupport.kt`: update `stopGrabbersQuietly`:
   ```kotlin
   internal fun stopGrabbersQuietly(vararg grabbers: FFmpegFrameGrabber?) {
       grabbers.forEach { g -> runCatching { g?.stop() } }
       grabbers.forEach { g -> runCatching { g?.release() } }
   }
   ```
2. In `DesktopGrabbers.kt`: in `openRemote`, wrap `RangedHttpInputStream(videoEp, ...)` and `FFmpegFrameGrabber(...)` in `try { ... } catch (t: Throwable) { runCatching { audio.release() }; runCatching { audioHttp.close() }; throw t }` so failed video opens do not leak `audioHttp`/`audio`.
3. In `DesktopPlayer.kt`:
   - Track `private var audioWorker: Thread? = null` and `private var videoWorker: Thread? = null`.
   - Add `stopAndJoinWorkers()` that increments `session`, interrupts `audioWorker` and `videoWorker`, wakes any blocked `AudioPipeline.input.put(...)` or `VideoDecoder.takeFree()` (by clearing/waking or closing pipeline/decoder as appropriate), and joins both threads with `THREAD_JOIN_MS` before clearing references.
   - Call `stopAndJoinWorkers()` at the start of `seekTo()` (before `pipeline?.flushForSeek` and `setTimestamp`) and at the start of `stopItem()`.
   - Update `waitIfPaused(sid: Long)` to loop `while (sink.isPaused && active(sid)) { Thread.sleep(PAUSE_POLL_MS) }`.
   - Guard `displayed` reads/writes/recycling in `presentOnce()` and `clearVideoReady()` with `private val presentLock = Any()`.
   - Wrap `startItem()` body in `try { ... } catch (t: Throwable) { stopItem(notifyEnded = false); throw t }`.

**Verify**: `./gradlew :desktopApp:jvmTest --tests "*DesktopPlayer*" --no-daemon` → exit 0.

### Step 3: Cancel in-flight `play()` jobs and move seeks off UI thread in `DesktopPlayerLayer` & `DesktopPlaybackController`

1. In `DesktopPlaybackController.kt`: add `private val onSeek: (Long) -> Unit = player::seekTo` constructor parameter and have `override fun seekTo(positionMillis: Long) = onSeek(positionMillis)`.
2. In `DesktopPlayerLayer.kt`:
   - Pass `::seekAsync` to `DesktopPlaybackController(..., onSeek = ::seekAsync, ...)` and `DesktopSponsorBlock(..., seekTo = ::seekAsync, ...)`.
   - Add `private var playJob: Job? = null`. In `play(request)`, cancel `playJob` (`playJob?.cancel()`) and assign `playJob = scope.launch { start(request) }`. Cancel `playJob` in `close()` and `dispose()`.
   - Inside `start(request)`, after `val resolved = withContext(io) { itemResolver.resolve(...) }`, check `currentCoroutineContext().ensureActive()` (and confirm `session` token is still current) before calling `player.play(...)`.

### Step 4: Reuse scratch buffer in `VolumeGainSink.write`

In `PcmSink.kt`: add `private var scratch = FloatArray(0)` to `VolumeGainSink` and in `write(samples, frames)` grow `scratch` only when `scratch.size < n`, then fill zeros (`scratch.fill(0f, 0, n)`) or scaled samples (`scratch[i] = samples[i] * gain`) and pass `scratch` to `inner.write(scratch, frames)`.

**Verify**: `./gradlew :desktopApp:jvmTest --no-daemon` → exit 0.

### Step 5: Add unit tests and run fast gate

**Verify**: `./tools/quality/kotlin-android/run-format.sh --fix && ./tools/quality/gate.sh fast` → exit 0.

## Test plan

- `AudioPipelineTest.kt`:
  - Play at `1.5x`, switch to `1.0x`, advance sink past segment boundary, assert `clockFrames()` never jumps backward (monotonically increases). Same for `0.5x -> 1.0x`.
  - Submit chunks, call `flushForSeek`, assert pre-seek chunks are dropped and never written to sink.
- `DesktopPlayerTest.kt` / `DesktopPlayerLayerTest.kt`:
  - Rapid double `play()` cancels the first in-flight resolve so only the second plays.
  - `close()` during in-flight `play()` cancels resolve and does not start playback.
- `PcmSinkTest.kt`:
  - `VolumeGainSink` with `muted = true` and `gain = 0.5f` writes zeros / scaled values correctly across varying frame counts.
- Verification: `./gradlew :desktopApp:jvmTest --no-daemon` → all pass.

## Done criteria

- [ ] `AudioPipeline.sourceFramesAt` is continuous across speed segment retirements and `flushForSeek` clears `input`
- [ ] `DesktopPlayer` interrupts and joins decode workers before `setTimestamp`/`stopGrabbersQuietly`, checks `active(sid)` in `waitIfPaused`, guards `displayed` with `presentLock`, and cleans up on `startItem` failure
- [ ] `DesktopPlayerLayer` cancels `playJob` on new `play()`/`close()`/`dispose()` and routes SponsorBlock + `DesktopPlaybackController` seeks through `seekAsync`
- [ ] `VolumeGainSink.write` reuses `scratch` buffer
- [ ] `./gradlew :desktopApp:jvmTest --no-daemon` and `./tools/quality/gate.sh fast` exit 0
- [ ] `plans/README.md` status row for `039` updated to `DONE`

## STOP conditions

Stop and report back (do not improvise) if:
- The excerpts in "Current state" do not match live code at `HEAD`.
- Joining decode workers in `DesktopPlayer.seekTo()` deadlocks on `RangedHttpInputStream` or `AudioPipeline.submit()` in tests (do not ship a hung shutdown — report the blocking call site).
- A verification command fails twice.

## Maintenance notes

- If `AudioPipeline.submit()` or `VideoDecoder.takeFree()` can block indefinitely when full, `stopAndJoinWorkers()` must unblock them (e.g. via `input.clear()` / `interrupt()`) before `join()`.
- Keep `AudioPipelineTest` covering multi-segment speed transitions whenever `SinkSegment` is modified.
