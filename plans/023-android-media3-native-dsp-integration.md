# Plan 023: Integrate `native/tubik-dsp` into Android Media3 via JNI

> **Executor instructions**: Follow this plan step by step. Run every
> verification command and confirm the expected result before moving to the
> next step. If anything in the "STOP conditions" section occurs, stop and
> report — do not improvise. When done, update the status row for this plan
> in `plans/README.md` — unless a reviewer dispatched you and told you they
> maintain the index.
>
> **Drift check (run first)**: `git diff --stat 32af881c8..HEAD -- app/build.gradle.kts app/src/main/cpp/CMakeLists.txt app/src/main/java/com/github/libretube/player/MusicRemovalAudioProcessor.kt app/src/main/java/com/github/libretube/player/OrtSpeechRuntime.kt`
> If any in-scope file changed since this plan was written, compare the
> "Current state" excerpts against the live code before proceeding; on a
> mismatch, treat it as a STOP condition.

## Status

- **Priority**: P1
- **Effort**: M
- **Risk**: MED
- **Depends on**: `plans/021-spike-on-device-music-removal-benchmark.md`, `plans/022-native-cpp-dsp-library-and-parity-tests.md`
- **Category**: architecture
- **Planned at**: commit `32af881c8`, 2026-11-29

## Why this matters

Wires `native/tubik-dsp` ([ADR-0004](../docs/adr/0004-native-cpp-dsp-c-abi.md)) into Android Media3's `MusicRemovalAudioProcessor` with a 1-call-per-buffer direct `ByteBuffer` JNI bridge, validates real-device throughput and listening quality against Plan 021's baseline, and retires the duplicated Kotlin DSP engine.

## Current state

- `app/build.gradle.kts`: links `libs.onnxruntime.android`, uses `externalNativeBuild.cmake` at `app/src/main/cpp/CMakeLists.txt` (`16 KB` page size flag), `prefab` not yet enabled.
- `app/src/main/java/com/github/libretube/player/MusicRemovalAudioProcessor.kt`: SPSC ring-buffer worker thread calling Kotlin `MusicRemovalEngine`.
- `app/src/main/java/com/github/libretube/player/OrtSpeechRuntime.kt`: caches `FastEnhancerSpeechModel` and `SileroVadGate` instances loaded from APK assets.

## Commands you will need

| Purpose | Command | Expected on success |
|---|---|---|
| Fast gate | `./tools/quality/gate.sh fast` | exit 0 |
| Player unit tests | `./gradlew :app:testDebugUnitTest --tests "com.github.libretube.player.*"` | BUILD SUCCESSFUL, all pass |
| On-device benchmark | `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.github.libretube.player.MusicRemovalDeviceBenchmarkTest` | pass; metrics logged |
| Full gate | `./tools/quality/gate.sh full` | exit 0 |

## Scope

**In scope** (the only files you should modify/create/remove):
- `app/build.gradle.kts` (enable `buildFeatures { prefab = true }`)
- `app/src/main/cpp/CMakeLists.txt` (add separate `tubik_dsp_jni` target linking `tubik-dsp` + `onnxruntime::onnxruntime`; keep `tubik_native` untouched)
- `app/src/main/cpp/tubik_dsp_jni.cpp` (create)
- `app/src/main/java/com/github/libretube/player/NativeMusicRemovalEngine.kt` (create)
- `app/src/main/java/com/github/libretube/player/{MusicRemovalAudioProcessor,OrtSpeechRuntime,MusicRemovalBenchmark}.kt`
- `app/src/test/java/com/github/libretube/player/` (update tests to target `NativeMusicRemovalEngine`)
- Retire superseded Kotlin DSP files: `FastEnhancerSpeechModel.kt`, `SileroVadGate.kt`, `SpeechPostFilter.kt`, `AudioResampler.kt` (and `MusicRemovalEngine.kt` once tests migrate)
- `docs/design/music-removal-benchmark.md` (record before/after metrics)
- `app/detekt-baseline.xml`, `baselines/file-size.json` (prune resolved entries only)

**Out of scope** (do NOT touch):
- `app/src/main/cpp/tubik_native.cpp` or `tools/quality/kotlin-android/native-decode-check.sh`
- `spikes/windows-player/` (updated in Plan 025)

## Git workflow

- Branch: `arch/023-android-media3-native-dsp-integration`
- Commit style: `feat(player): back Android MusicRemovalAudioProcessor with native tubik-dsp`
- Do NOT push or open a PR unless instructed.

## Steps

### Step 1: Wire Prefab + `tubik_dsp_jni` in CMake and Gradle

1. Enable `prefab = true` in `app/build.gradle.kts`.
2. In `app/src/main/cpp/CMakeLists.txt`, add `find_package(onnxruntime REQUIRED CONFIG)` and `add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../native/tubik-dsp tubik_dsp_build)`, creating a separate `SHARED` target `tubik_dsp_jni` with `-Wl,-z,max-page-size=16384`. Leave `tubik_native` and its `-fno-vectorize` flags untouched.

**Verify**: `./gradlew :app:assembleDebug` → exit 0; inspect APK `lib/` to confirm `libtubik_dsp_jni.so` links `libonnxruntime.so` without duplicating it.

### Step 2: Implement `tubik_dsp_jni.cpp` and `NativeMusicRemovalEngine.kt`

Implement a zero-copy direct `ByteBuffer` JNI bridge (`nativeCreate`, `nativeProcessHop`, `nativeDrain`, `nativeReset`, `nativeSetEnabled`, `nativeSetPlaybackSpeed`, `nativeDestroy`) and expose it via `NativeMusicRemovalEngine`, preserving **Overload Mute** callbacks and status flags.

**Verify**: `./gradlew :app:testDebugUnitTest --tests "com.github.libretube.player.NativeMusicRemovalEngineTest"` → all pass.

### Step 3: Switch `OrtSpeechRuntime` and `MusicRemovalAudioProcessor` to `NativeMusicRemovalEngine`

Update `OrtSpeechRuntime` to pass `.onnx` asset bytes (or asset file descriptors) to `NativeMusicRemovalEngine`, and wire `MusicRemovalAudioProcessor` to call it with 1 JNI crossing per hop/buffer while keeping SPSC ring-buffer worker lifecycle, flush-generation guards, and **Preferred Speed** 1.5× cap intact.

**Verify**: `./gradlew :app:testDebugUnitTest --tests "com.github.libretube.player.*"` → all pass; `./tools/quality/gate.sh fast` → exit 0.

### Step 4: Run on-device benchmark and listening QA

Run `MusicRemovalDeviceBenchmarkTest` on physical Android hardware, compare p50/p95/p99 hop times and sustained realtime multiplier against Plan 021's Kotlin baseline, and append results to `docs/design/music-removal-benchmark.md`. Manually verify seek, background/PiP switch, toggle fade-in from silence, and offline download playback.

**Verify**: Benchmark log shows sustained realtime >= 1.5× without **Overload Mute** and improved or parity p95/p99 latency.

### Step 5: Retire superseded Kotlin DSP files and run full gate

Remove `FastEnhancerSpeechModel.kt`, `SileroVadGate.kt`, `SpeechPostFilter.kt`, `AudioResampler.kt`, and `MusicRemovalEngine.kt` (once all callers/tests use `NativeMusicRemovalEngine`), prune `app/detekt-baseline.xml` and `baselines/file-size.json`, and run the full gate.

**Verify**: `./tools/quality/gate.sh full` → exit 0.

## Test plan

- `NativeMusicRemovalEngineTest`, `MusicRemovalAudioProcessorTest`, `MusicRemovalBenchmarkTest` (JVM).
- `MusicRemovalDeviceBenchmarkTest` (physical Android device).
- Verification: `./tools/quality/gate.sh full` → exit 0.

## STOP conditions

- APK size increases unexpectedly from duplicate `libonnxruntime.so` packaging.
- On-device p95/p99 latency regresses compared to Plan 021's recorded Kotlin baseline.
- Any raw-audio leakage on seek, toggle, PiP transition, or **Overload Mute**.
- `native-decode-check.sh` or `native-dsp-check.sh` fails.

## Done criteria

- [ ] `MusicRemovalAudioProcessor` runs exclusively on `native/tubik-dsp` via `tubik_dsp_jni`.
- [ ] Before/after benchmark results recorded in `docs/design/music-removal-benchmark.md`.
- [ ] Superseded Kotlin DSP implementation files removed and baselines pruned.
- [ ] `./tools/quality/gate.sh full` exits 0.
- [ ] `plans/README.md` status row updated.
