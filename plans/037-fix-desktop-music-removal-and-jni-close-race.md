# Plan 037: Fix desktop Music Removal fail-open and `NativeMusicRemovalEngine` JNI close race

> **Executor instructions**: Follow this plan step by step. Run every
> verification command and confirm the expected result before moving to the
> next step. If anything in the "STOP conditions" section occurs, stop and
> report — do not improvise. When done, update the status row for this plan
> in `plans/README.md` — unless a reviewer dispatched you and told you they
> maintain the index.
>
> **Drift check (run first)**: `git diff --stat ccbaf0d1d..HEAD -- desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayerLayer.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayer.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/AudioPipeline.kt core-player/src/commonMain/kotlin/com/github/libretube/player/NativeMusicRemovalEngine.kt desktopApp/src/jvmTest/kotlin/com/github/libretube/desktop/player/ core-player/src/jvmTest/kotlin/com/github/libretube/player/`
> If any in-scope file changed since this plan was written, compare the
> "Current state" excerpts against the live code before proceeding; on a
> mismatch, treat it as a STOP condition.

## Status

- **Priority**: P1
- **Effort**: S
- **Risk**: LOW
- **Depends on**: none
- **Category**: bug
- **Planned at**: commit `ccbaf0d1d`, 2026-12-13

## Why this matters

Tubik's **Music Removal** invariant (ADR-0002 / ADR-0004) requires that when **Music Removal** is on (and the channel has no **Channel Opt-Out**), only speech processed by `tubik-dsp` or silence (**Overload Mute**) can reach the sound device. Currently, `DesktopPlayerLayer` freezes `!accessControl.isMusicRemovalEnabledForChannel(...)` as `channelOptOut` at playback start: if a video starts while global **Music Removal** is off, turning it on mid-video has zero effect and unprocessed music keeps playing. Separately, `NativeMusicRemovalEngine` holds a raw C++ `nativeHandle: Long` without synchronization, so if a DSP hop takes longer than `DesktopPlayer`'s 500 ms worker join during `close()`, `nativeDestroy(handle)` can free the C++ handle while `nativeProcessBuffer` is still running, causing a native use-after-free / SIGSEGV.

## Current state

- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayerLayer.kt:407-416` — snapshots `channelOptOut` at video start:
  ```kotlin
  ownerChannelId = request.ownerChannelId
  val channelOptOut = !accessControl.isMusicRemovalEnabledForChannel(request.ownerChannelId)
  val token = session.nextSessionToken()
  session.bindTrack(token, request.videoId, request.ownerChannelId)
  playback.refresh()
  try {
      val resolved = withContext(io) { itemResolver.resolve(request, channelOptOut) }
      withContext(playerDispatcher) {
          player.play(resolved.item, startMs = request.timestampSeconds * 1000L)
      }
  ```
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayerLayer.kt:468-473` — does the same in `restartCurrent`:
  ```kotlin
  private suspend fun restartCurrent(videoId: String, startMs: Long) {
      val channelOptOut = !accessControl.isMusicRemovalEnabledForChannel(ownerChannelId)
      runCatching {
          withContext(playerDispatcher) {
              player.playVideoId(videoId, channelOptOut = channelOptOut, startMs = startMs)
          }
      }
  ```
- `core-domain/src/commonMain/kotlin/com/github/libretube/util/AccessControl.kt:307-311` — `isMusicRemovalEnabledForChannel` returns `false` whenever global `musicRemovalEnabled` is `false` OR the channel is opted out:
  ```kotlin
  fun isMusicRemovalEnabledForChannel(channelIdOrUrl: String?): Boolean {
      val normalized = normalizeChannelId(channelIdOrUrl)
      return storage.musicRemovalEnabled &&
          (normalized == null || normalized !in storage.musicRemovalDisabledChannels)
  }
  ```
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayer.kt:324-329` — stamps every decoded `PcmChunk` with the immutable `item.channelOptOut`:
  ```kotlin
  pipe.submit(PcmChunk(sample.pcm, sample.frames, item.channelOptOut))
  ```
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/AudioPipeline.kt:190-191` — evaluates `mr = musicRemoval && !chunk.optOut`, permanently forcing `mr = false` when `item.channelOptOut == true`.
- `core-player/src/commonMain/kotlin/com/github/libretube/player/NativeMusicRemovalEngine.kt:95, 217-234, 354-369` — `nativeHandle` is unsynchronized; `processBuffer`, `drainBuffer`, `reset`, `configure`, and `destroyHandle` (`close`) can race on `nativeHandle`:
  ```kotlin
  private var nativeHandle: Long = 0L
  ...
  val handle = nativeHandle
  return if (handle == 0L) {
      isMutedForOverload = enabled
      NativeProcessResult(0, isMuted = enabled, startsFromSilence = false)
  } else {
      syncRuntimeControls(handle, enabled, playbackSpeed)
      val written =
          NativeMusicRemovalBridge.nativeProcessBuffer(
              handle = handle,
              ...
  ```
- **Domain constraints (`GLOSSARY.md` & `ADR-0002`)**:
  - **Music Removal**: "When switched on during playback, only processed speech fades in from silence."
  - **Channel Opt-Out**: "A per-channel override that turns off **Music Removal** for one channel while the global **Music Removal** switch stays on."
  - `PlaybackSession` (`core-player`) already computes effective per-channel **Music Removal** reactively (`session.bindTrack(...)`) and calls `player.enableMusicRemoval(...)`.

## Commands you will need

| Purpose | Command | Expected on success |
|---|---|---|
| Core-player tests | `./gradlew :core-player:jvmTest --no-daemon` | exit 0, all tests pass |
| Desktop tests | `./gradlew :desktopApp:jvmTest --no-daemon` | exit 0, all tests pass |
| Format fix | `./tools/quality/kotlin-android/run-format.sh --fix` | exit 0 |
| Fast gate (required) | `./tools/quality/gate.sh fast` | exit 0 |

## Scope

**In scope**:
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayerLayer.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayer.kt` (only if needed; keep `DesktopMediaItem.channelOptOut` defaulting to `false` so existing tests compile)
- `core-player/src/commonMain/kotlin/com/github/libretube/player/NativeMusicRemovalEngine.kt`
- `desktopApp/src/jvmTest/kotlin/com/github/libretube/desktop/player/DesktopPlayerLayerTest.kt` (or new `DesktopMusicRemovalToggleTest.kt` in the same package)
- `core-player/src/jvmTest/kotlin/com/github/libretube/player/NativeMusicRemovalEngineTest.kt`

**Out of scope**:
- `native/tubik-dsp/` C++ sources
- `app/src/main/java/com/github/libretube/audio/MusicRemovalAudioProcessor.kt` (Android)
- `AudioPipeline.sourceFramesAt` and `DesktopPlayer.seekTo`/`stopItem` worker join (covered by Plan 039)

## Git workflow

- Branch: `advisor/037-fix-desktop-music-removal-and-jni-close-race`
- Commit style: conventional commits, e.g. `fix(desktop): honor mid-playback Music Removal toggles` and `fix(player): guard NativeMusicRemovalEngine JNI handle on close`
- Do NOT push or open a PR unless instructed.

## Steps

### Step 1: Remove frozen `channelOptOut` override from `DesktopPlayerLayer`

In `DesktopPlayerLayer.kt`:
1. In `start(request: PlayRequest)` (around line 408), stop computing `val channelOptOut = !accessControl.isMusicRemovalEnabledForChannel(request.ownerChannelId)`. Pass `channelOptOut = false` to `itemResolver.resolve(request, channelOptOut = false)` so `PlaybackSession` → `player.enableMusicRemoval(...)` is the single source of truth for both global **Music Removal** and per-channel **Channel Opt-Out**.
2. In `restartCurrent(videoId: String, startMs: Long)` (around line 469), pass `channelOptOut = false` to `player.playVideoId(videoId, channelOptOut = false, startMs = startMs)`.
3. Verify `PlaybackSession` is already bound via `session.bindTrack(token, request.videoId, request.ownerChannelId)` and that toggling global Music Removal or Channel Opt-Out in `AccessControl` updates `session.state` and calls `player.enableMusicRemoval(...)`.

**Verify**: `./gradlew :desktopApp:jvmTest --no-daemon` → exit 0.

### Step 2: Synchronize `NativeMusicRemovalEngine` JNI handle access and `destroyHandle()`

In `core-player/src/commonMain/kotlin/com/github/libretube/player/NativeMusicRemovalEngine.kt`:
1. Add `private val handleLock = Any()` to `NativeMusicRemovalEngine`.
2. Wrap all methods that read, configure, invoke, reset, or destroy `nativeHandle` in `synchronized(handleLock)`:
   - `configure(...)`
   - `processBuffer(...)`
   - `drainBuffer(...)`
   - `reset()`
   - `close()` / `destroyHandle()`
3. Inside `processBuffer` and `drainBuffer`, read `val handle = nativeHandle` inside `synchronized(handleLock)`; if `handle == 0L`, return the fail-closed `NativeProcessResult(0, isMuted = enabled, startsFromSilence = false)` immediately without calling any `NativeMusicRemovalBridge` JNI method.
4. Keep `isMutedForOverload`, `isUsingFallbackModel`, `sampleRate`, `hopSize`, `latencySamples` consistent inside the lock (or `@Volatile` if read from other threads without holding `handleLock`).

**Verify**: `./gradlew :core-player:jvmTest --no-daemon` → exit 0.

### Step 3: Add regression tests for mid-playback toggle and concurrent `close()`

1. In `desktopApp/src/jvmTest/kotlin/com/github/libretube/desktop/player/` (check `DesktopPlayerLayerTest.kt` for the existing test harness pattern): add a test that starts playback with global `musicRemovalEnabled = false`, then toggles `musicRemovalEnabled = true` mid-stream, and verifies `player.musicRemoval` (or the fake `DesktopPlayer` / `PlaybackSession` sink) transitions to `true` and is NOT blocked by `channelOptOut = true`. Also verify toggling `Channel Opt-Out` off mid-stream enables Music Removal.
2. In `core-player/src/jvmTest/kotlin/com/github/libretube/player/NativeMusicRemovalEngineTest.kt`: add a concurrency stress test calling `processBuffer(...)` / `reset()` repeatedly on one thread while another thread calls `close()`, verifying no exception or crash occurs and post-close `processBuffer(..., enabled = true)` returns `isMuted = true` with `0` frames.

**Verify**: `./gradlew :core-player:jvmTest :desktopApp:jvmTest --no-daemon` → exit 0, including the new tests.

### Step 4: Run formatting and mandatory fast gate

**Verify**: `./tools/quality/kotlin-android/run-format.sh --fix && ./tools/quality/gate.sh fast` → exit 0.

## Test plan

- `desktopApp/src/jvmTest/kotlin/com/github/libretube/desktop/player/DesktopPlayerLayerTest.kt` (model after existing tests in that file):
  - Start video with `musicRemovalEnabled = false` -> toggle `true` mid-playback -> verify Music Removal enabled on player.
  - Start video with `Channel Opt-Out` active -> remove opt-out mid-playback -> verify Music Removal enabled on player.
- `core-player/src/jvmTest/kotlin/com/github/libretube/player/NativeMusicRemovalEngineTest.kt` (model after existing tests in that file):
  - Concurrent `processBuffer`/`reset` + `close()` does not throw and returns fail-closed muted output once closed.
- Verification: `./gradlew :core-player:jvmTest :desktopApp:jvmTest --no-daemon` → all pass.

## Done criteria

- [ ] `DesktopPlayerLayer.kt` no longer passes `!accessControl.isMusicRemovalEnabledForChannel(...)` as a frozen `channelOptOut`
- [ ] `NativeMusicRemovalEngine.kt` guards all `nativeHandle` dereferences and `destroyHandle()` with `synchronized(handleLock)`
- [ ] New tests in `:core-player` and `:desktopApp` exist and pass
- [ ] `./tools/quality/gate.sh fast` exits 0
- [ ] Only in-scope files (plus `plans/README.md` status row) modified in `git status`
- [ ] `plans/README.md` status row for `037` updated to `DONE`

## STOP conditions

Stop and report back (do not improvise) if:
- The excerpts in "Current state" do not match live code at `HEAD`.
- `PlaybackSession` on desktop does NOT wire `player.enableMusicRemoval(...)` reactively when `AccessControl` changes (if that wiring is missing, stop and report).
- A verification command fails twice after a reasonable fix attempt.
- Fixing the race appears to require modifying C++ code in `native/tubik-dsp/`.

## Maintenance notes

- `DesktopMediaItem.channelOptOut` and `PcmChunk.optOut` remain on the data classes so `AudioPipelineTest` continues testing the `optOut` flag directly; in production `DesktopPlayerLayer` always passes `false` so `PlaybackSession` is the single authority.
- If `DesktopPlayerLayer` later adds a non-`PlaybackSession` audio path, it must still route Music Removal state through `AudioPipeline.setMusicRemoval(Boolean)`.
