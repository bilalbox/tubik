# Plan 040: Fix `DefaultDownloadEngine` concurrency race, `SabrDownloadProvider` flush, and relocate `:core-downloads` tests

> **Executor instructions**: Follow this plan step by step. Run every
> verification command and confirm the expected result before moving to the
> next step. If anything in the "STOP conditions" section occurs, stop and
> report — do not improvise. When done, update the status row for this plan
> in `plans/README.md` — unless a reviewer dispatched you and told you they
> maintain the index.
>
> **Drift check (run first)**: `git diff --stat ccbaf0d1d..HEAD -- core-downloads/src/commonMain/kotlin/com/github/libretube/downloads/DefaultDownloadEngine.kt core-downloads/src/commonMain/kotlin/com/github/libretube/downloads/SabrDownloadProvider.kt core-downloads/src/jvmTest/kotlin/com/github/libretube/downloads/DefaultDownloadEngineTest.kt app/src/test/java/com/github/libretube/repo/RawByteStreamDownloadProviderTest.kt app/src/test/java/com/github/libretube/repo/SabrDownloadProviderTest.kt`
> If any in-scope file changed since this plan was written, compare the
> "Current state" excerpts against the live code before proceeding; on a
> mismatch, treat it as a STOP condition.

## Status

- **Priority**: P1
- **Effort**: M
- **Risk**: LOW
- **Depends on**: none
- **Category**: bug
- **Planned at**: commit `ccbaf0d1d`, 2026-12-13

## Why this matters

`DefaultDownloadEngine` (shared by Android and Desktop) currently does not call `downloadQueue.markRunning(item.id)` until *after* `streamSource.loadStreams(item.videoId)` completes. While stream resolution is in flight, `downloadQueue.isRunning(id)` is `false` and `downloadQueue.activeCount()` is `0`, so double-tapping Resume launches two concurrent coroutines appending to the same file (corrupting it), and batch-enqueuing items bypasses `maxConcurrentDownloads`. Separately, `SabrDownloadProvider` persists `sabrNextSegmentNumber` to Room before flushing Okio's `BufferedSink`, risking corrupt resumes on crash, and pure-JVM provider tests (`RawByteStreamDownloadProviderTest`, `SabrDownloadProviderTest`) remain stranded in `:app/src/test` while `DefaultDownloadEngine.kt` transfer-loop coverage sits at ~23.8%.

## Current state

- `core-downloads/src/commonMain/kotlin/com/github/libretube/downloads/DefaultDownloadEngine.kt:56-87, 148-158, 228-230`:
  - `start` (lines 56-62) and `resume` (lines 68-87) check `downloadQueue.isRunning(id)` / `mayStartNewDownload()` and launch `selectFormatAndDownloadFile(file)` without marking the item running first.
  - `selectFormatAndDownloadFile` (lines 148-158) suspends on `streamSource.loadStreams(item.videoId)` before calling `downloadFile(item, provider)`, where `downloadQueue.markRunning(item.id)` is finally called at line 229.
- `core-downloads/src/commonMain/kotlin/com/github/libretube/downloads/SabrDownloadProvider.kt:96-106` — writes `segment.data` into `BufferedSink` and immediately calls `persistProgress(item)` without `sink.emit()` (unlike `RawByteStreamDownloadProvider.kt:86` which calls `sink.emit()`):
  ```kotlin
  for (chunk in segment.data) {
      sink.write(chunk.array, chunk.offset, chunk.length)
  }

  downloadHandle.nextSegmentNumber = segment.sequenceNumber + 1
  currentPositionMillis += segment.duration

  item.currentDownloadPositionMillis = currentPositionMillis
  item.sabrNextSegmentNumber = downloadHandle.nextSegmentNumber
  persistProgress(item)
  ```
- `core-downloads/src/jvmTest/kotlin/com/github/libretube/downloads/DefaultDownloadEngineTest.kt:60-65` — `FakeStreamSource.loadStreams` returns `null`, short-circuiting `downloadFile()`.
- `app/src/test/java/com/github/libretube/repo/RawByteStreamDownloadProviderTest.kt` (267 lines) and `SabrDownloadProviderTest.kt` (225 lines) — pure JVM JUnit tests stranded in `:app/src/test` with zero Android imports.

## Commands you will need

| Purpose | Command | Expected on success |
|---|---|---|
| Core-downloads tests | `./gradlew :core-downloads:jvmTest --no-daemon` | exit 0, all pass |
| Format fix | `./tools/quality/kotlin-android/run-format.sh --fix` | exit 0 |
| Full gate (required — moves `:app` tests & raises `:core-downloads` Kover) | `./tools/quality/gate.sh full` | exit 0 |

## Scope

**In scope**:
- `core-downloads/src/commonMain/kotlin/com/github/libretube/downloads/DefaultDownloadEngine.kt`
- `core-downloads/src/commonMain/kotlin/com/github/libretube/downloads/SabrDownloadProvider.kt`
- `core-downloads/src/jvmTest/kotlin/com/github/libretube/downloads/DefaultDownloadEngineTest.kt`
- Move `app/src/test/java/com/github/libretube/repo/RawByteStreamDownloadProviderTest.kt` → `core-downloads/src/jvmTest/kotlin/com/github/libretube/downloads/RawByteStreamDownloadProviderTest.kt`
- Move `app/src/test/java/com/github/libretube/repo/SabrDownloadProviderTest.kt` → `core-downloads/src/jvmTest/kotlin/com/github/libretube/downloads/SabrDownloadProviderTest.kt`

**Out of scope**:
- `app/src/main/java/com/github/libretube/services/DownloadService.kt` and `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopDownloadStarter.kt` (Plan 042)
- `baselines/coverage.json` update (Plan 041)

## Git workflow

- Branch: `advisor/040-fix-download-engine-race-and-tests`
- Commit style: conventional commits, e.g. `fix(downloads): mark downloads running before stream resolution and flush SABR sink`
- Do NOT push or open a PR unless instructed.

## Steps

### Step 1: Fix `DefaultDownloadEngine` concurrency & duplicate-resume race

In `DefaultDownloadEngine.kt`:
1. In `start(...)`, `resume(id)`, and `startNextEnqueueDownload()` (check all callers of `selectFormatAndDownloadFile`), call `downloadQueue.markRunning(item.id)` (or `downloadQueue.enqueue(id)` + `markRunning(id)`) **synchronously before** launching `selectFormatAndDownloadFile(...)` / suspending on `loadStreams`.
2. Ensure `mayStartNewDownload()` sees the newly marked running item immediately so consecutive `start()` / `resume()` calls respect `maxConcurrentDownloads` even while `loadStreams` is suspended.
3. Verify every early-return, exception, or cancellation path in `selectFormatAndDownloadFile` (e.g., `store.findDownloadItemById(id) == null`, `streams == null`, `provider == null`, `CancellationException`) releases the running slot (`markFailed` / `remove`) and calls `startNextEnqueueDownload()` + `stopServiceIfDone()`.
4. Add an optional constructor parameter (with default matching current `createDownloadProvider`) or `internal` factory seam on `DefaultDownloadEngine` so unit tests can supply a fake `DownloadProvider` alongside `FakeStreamSource`.

**Verify**: `./gradlew :core-downloads:jvmTest --no-daemon` → exit 0.

### Step 2: Flush `BufferedSink` in `SabrDownloadProvider` before persisting progress

In `SabrDownloadProvider.kt` (around line 98):
Add `sink.emit()` immediately after the `for (chunk in segment.data)` write loop and before `persistProgress(item)`.

**Verify**: `./gradlew :core-downloads:jvmTest --no-daemon` → exit 0.

### Step 3: Relocate stranded provider tests to `:core-downloads` and expand `DefaultDownloadEngineTest`

1. Move `RawByteStreamDownloadProviderTest.kt` and `SabrDownloadProviderTest.kt` from `app/src/test/java/com/github/libretube/repo/` to `core-downloads/src/jvmTest/kotlin/com/github/libretube/downloads/` and update their `package` declaration to `com.github.libretube.downloads` (remove any unused imports).
2. In `DefaultDownloadEngineTest.kt`, add tests covering:
   - Double `resume(id)` while `loadStreams` is suspended launches only one download.
   - Enqueuing 2 items with `maxConcurrentDownloads = 1` while `loadStreams` is suspended queues the 2nd item instead of running both concurrently.
   - `downloadFile()` happy path: progress events, file bytes written, completion status (`Completed`), `startNextEnqueueDownload()`.
   - Mid-transfer `pause(id)` and `stop(id)` behavior.

**Verify**: `./gradlew :core-downloads:jvmTest --no-daemon` → exit 0, all moved + new tests pass.

### Step 4: Run formatting and full quality gate

**Verify**: `./tools/quality/kotlin-android/run-format.sh --fix && ./tools/quality/gate.sh full` → exit 0.

## Test plan

- Moved tests: `RawByteStreamDownloadProviderTest`, `SabrDownloadProviderTest` running in `:core-downloads:jvmTest`.
- New tests in `DefaultDownloadEngineTest`:
  - Duplicate `resume(id)` during suspended `loadStreams`
  - Concurrency cap (`maxConcurrentDownloads = 1`) during suspended `loadStreams`
  - Full transfer loop (progress, completion, pause, stop)
- Verification: `./tools/quality/gate.sh full` → exit 0.

## Done criteria

- [ ] `DefaultDownloadEngine` marks items running synchronously before `loadStreams`
- [ ] `SabrDownloadProvider` calls `sink.emit()` before `persistProgress(item)`
- [ ] `RawByteStreamDownloadProviderTest` and `SabrDownloadProviderTest` live in `core-downloads/src/jvmTest` and pass
- [ ] `DefaultDownloadEngineTest` covers transfer loop, concurrency cap, and duplicate resume
- [ ] `./tools/quality/gate.sh full` exits 0
- [ ] `plans/README.md` status row for `040` updated to `DONE`

## STOP conditions

Stop and report back (do not improvise) if:
- The excerpts in "Current state" do not match live code at `HEAD`.
- Moving the provider tests to `:core-downloads/src/jvmTest` requires adding new dependencies to `core-downloads/build.gradle.kts` / `gradle.lockfile` (report the missing test dependency first).
- `./tools/quality/gate.sh full` fails twice.

## Maintenance notes

- If `DownloadQueue` adds new terminal states, ensure `selectFormatAndDownloadFile` releases the running slot on all non-success exits before `loadStreams` returns.
