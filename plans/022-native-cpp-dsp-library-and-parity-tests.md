# Plan 022: Native C++17 DSP library (`native/tubik-dsp`) and parity tests

> **Executor instructions**: Follow this plan step by step. Run every
> verification command and confirm the expected result before moving to the
> next step. If anything in the "STOP conditions" section occurs, stop and
> report — do not improvise. When done, update the status row for this plan
> in `plans/README.md` — unless a reviewer dispatched you and told you they
> maintain the index.
>
> **Drift check (run first)**: `git diff --stat 32af881c8..HEAD -- app/src/main/java/com/github/libretube/player/MusicRemovalEngine.kt app/src/main/java/com/github/libretube/player/FastEnhancerSpeechModel.kt app/src/main/java/com/github/libretube/player/SileroVadGate.kt app/src/main/java/com/github/libretube/player/SpeechPostFilter.kt app/src/main/java/com/github/libretube/player/AudioResampler.kt app/src/main/java/com/github/libretube/player/OrtSpeechRuntime.kt app/src/main/cpp/CMakeLists.txt`
> If any in-scope file changed since this plan was written, compare the
> "Current state" excerpts against the live code before proceeding; on a
> mismatch, treat it as a STOP condition.

## Status

- **Priority**: P1
- **Effort**: L
- **Risk**: MED
- **Depends on**: `plans/021-spike-on-device-music-removal-benchmark.md`
- **Category**: architecture
- **Planned at**: commit `32af881c8`, 2026-11-29

## Why this matters

Per [ADR-0004](../docs/adr/0004-native-cpp-dsp-c-abi.md), moving **Music Removal** into a standalone, player-agnostic C++17 library behind a pure C ABI (`tubik_dsp.h`) gives Android (Media3) and future desktop targets (`libmpv` + `libavfilter`) a single DSP source of truth while eliminating per-hop JNI/ART allocations and GC pauses. Building and proving numerical parity and sanitizer safety in `native/tubik-dsp` first avoids debugging C++ DSP math and Android Media3 plumbing at the same time.

## Current state

- `app/src/main/java/com/github/libretube/player/{MusicRemovalEngine,FastEnhancerSpeechModel,SileroVadGate,SpeechPostFilter,AudioResampler,OrtSpeechRuntime}.kt`: ~2,000 LOC implementing 16 kHz mono 512-sample hop **Music Removal**, 64 ms total latency, **Overload Mute**, Tiny fallback downshift, silence fade-in, and EOS drain.
- `app/src/main/assets/{fastenhancer_s_16k,fastenhancer_t_16k,silero_vad}.onnx`: bundled ONNX models.
- `app/src/main/cpp/CMakeLists.txt`: NDK 28.2.13676358 + CMake 3.22.1 (currently builds `tubik_native.cpp` with `-fno-vectorize` for an NDK r28 clang workaround).
- `.github/workflows/codeql.yml`: already scans `c-cpp`.
- `tools/quality/kotlin-android/native-decode-check.sh` and `tools/quality/kotlin-android/gate.sh`: existing native check pattern in `full` gate.

## Commands you will need

| Purpose | Command | Expected on success |
|---|---|---|
| Native host build & ASan/UBSan tests | `./tools/quality/kotlin-android/native-dsp-check.sh` | exit 0; all parity & safety tests pass |
| Fast gate | `./tools/quality/gate.sh fast` | exit 0 |
| Full gate | `./tools/quality/gate.sh full` | exit 0 |

## Scope

**In scope** (the only files you should modify/create):
- `native/tubik-dsp/CMakeLists.txt` (create)
- `native/tubik-dsp/include/tubik_dsp.h` (create)
- `native/tubik-dsp/src/{dsp_api.cpp,music_removal_engine.cpp,fastenhancer_model.cpp,silero_vad_gate.cpp,speech_post_filter.cpp,audio_resampler.cpp,ort_session.cpp}` (create)
- `native/tubik-dsp/third_party/pffft/` (create — vendored BSD-licensed FFT with attribution/license file)
- `native/tubik-dsp/tests/` (create — C++ unit, parity, fail-closed, Overload Mute, seek reset, EOS drain, zero-alloc tests, and `fixtures/`)
- `app/src/test/java/com/github/libretube/player/GoldenDspFixtureExporterTest.kt` (create — temporary or repeatable JVM fixture generator)
- `tools/quality/kotlin-android/native-dsp-check.sh` (create)
- `tools/quality/kotlin-android/gate.sh` (wire `native-dsp-check.sh` in `full` mode)
- `.github/workflows/ci.yml` (add host C++ ASan/UBSan test run)

**Out of scope** (do NOT touch):
- `app/src/main/cpp/tubik_native.cpp` or `app/build.gradle.kts`
- `MusicRemovalAudioProcessor.kt`, `OrtSpeechRuntime.kt`, or any `:app` playback wiring (handled in Plan 023)

## Git workflow

- Branch: `arch/022-native-cpp-dsp-library-and-parity-tests`
- Commit style: `feat(dsp): add cross-platform C++17 tubik-dsp library and parity tests`
- Do NOT push or open a PR unless instructed.

## Steps

### Step 1: Export deterministic golden fixtures from Kotlin `MusicRemovalEngine`

Create a JVM test utility (`GoldenDspFixtureExporterTest.kt`) that feeds deterministic inputs (synthetic speech+music mix, pure silence, pure music, mid-stream enable/disable toggle, seek reset, forced **Overload Mute** + recovery, and EOS drain) through the existing Kotlin `MusicRemovalEngine` and writes binary/raw float32 golden fixtures into `native/tubik-dsp/tests/fixtures/`.

**Verify**: `./gradlew :app:testDebugUnitTest --tests "com.github.libretube.player.GoldenDspFixtureExporterTest"` → exit 0 and fixtures generated.

### Step 2: Define pure C99 ABI (`native/tubik-dsp/include/tubik_dsp.h`)

Define opaque handle `tubik_dsp_t*`, `tubik_dsp_config_t` (intra-op threads, XNNPACK toggle, overload/downshift sustain hops, custom clock callback for deterministic testing), `tubik_dsp_status_t` (`is_muted_overload`, `is_using_fallback`, `starts_from_silence`, `latency_samples`), lifecycle (`tubik_dsp_create_from_memory`, `tubik_dsp_reset`, `tubik_dsp_destroy`), runtime controls (`tubik_dsp_set_enabled`, `tubik_dsp_set_playback_speed`), and streaming PCM (`tubik_dsp_process_interleaved_f32`, `tubik_dsp_process_interleaved_s16`, `tubik_dsp_drain`, `tubik_dsp_telemetry`).

**Verify**: Compile a C99 header-only smoke test with `-std=c99 -Wall -Wextra -Werror` → exit 0.

### Step 3: Implement `AudioResampler` and `SpeechPostFilter` in C++17

1. Port `AudioResampler.kt` (8th-order Butterworth low-pass + streaming linear interpolation + `reset_to_silence()`) into `audio_resampler.cpp`.
2. Vendor `pffft` (recording its BSD license) and port `SpeechPostFilter.kt` (3 biquads + 512-point overlap-add spectral Wiener post-filter + closed-gate delay fast-path) into `speech_post_filter.cpp` with zero per-hop heap allocations.

**Verify**: Build and run C++ unit tests for resampler and post-filter against Kotlin golden vectors → pass within float32 tolerance (`RMS < 1e-4`).

### Step 4: Implement ONNX Runtime C API `FastEnhancerModel` and `SileroVadGate`

1. In `ort_session.cpp`, `fastenhancer_model.cpp`, and `silero_vad_gate.cpp`, configure ORT C API with `intra_op_num_threads = 1`, `inter_op_num_threads = 1`, `session.intra_op.allow_spinning = 0`, optional XNNPACK EP, and pre-bound `Ort::IoBinding` / pointer-swapped cache tensors.
2. Match `FastEnhancerSpeechModel.kt` (2×256-sample hops per 512-sample pipeline hop) and `SileroVadGate.kt` (64-sample context + 512-sample frame + 1-hop lookahead).

**Verify**: Build and run C++ model & VAD tests with real `.onnx` assets from `app/src/main/assets/` → pass.

### Step 5: Implement `MusicRemovalEngine` state machine and C ABI wrapper

Port `MusicRemovalEngine.kt` (`OverloadMonitor` EMA + streaks, Tiny fallback downshift, `GeometryAdaptedStage` if fallback geometry differs, click-free silence fade-in crossfade, fail-closed silence on unloaded/error state, EOS drain) into `music_removal_engine.cpp` and `dsp_api.cpp`.

**Verify**: Run full C++ parity suite against Step 1 golden fixtures under `-fsanitize=address,undefined` → zero leaks/UB, muted windows strictly `0.0f`, steady speech `RMS < 1e-3`.

### Step 6: Wire `native-dsp-check.sh` into `gate.sh full` and CI

1. Create `tools/quality/kotlin-android/native-dsp-check.sh` to build & run the host ASan/UBSan test suite and verify NDK `arm64-v8a` cross-compilation.
2. Invoke `native-dsp-check.sh` in `tools/quality/kotlin-android/gate.sh` (`full` mode) and `.github/workflows/ci.yml`.

**Verify**: `./tools/quality/kotlin-android/native-dsp-check.sh` → exit 0; `./tools/quality/gate.sh full` → exit 0.

## Test plan

- `GoldenDspFixtureExporterTest` (JVM) + C++ native test binary under AddressSanitizer & UndefinedBehaviorSanitizer.
- Custom `operator new` hook in test binary asserting zero heap allocations inside `tubik_dsp_process_*` after warmup.
- Verification: `./tools/quality/gate.sh full` → exit 0.

## STOP conditions

- Numerical drift against Kotlin golden outputs exceeds `RMS > 1e-3` on steady speech or any non-zero sample appears during muted/fail-closed windows.
- ASan/UBSan or allocation counter reports memory errors or per-hop heap allocations.
- NDK clang miscompiles any SIMD path on `arm64-v8a` or `x86_64`.

## Done criteria

- [ ] `native/tubik-dsp/` builds cleanly on host and NDK `arm64-v8a` with zero warnings.
- [ ] All parity, fail-closed, **Overload Mute**, seek-reset, EOS drain, and zero-alloc tests pass under ASan/UBSan.
- [ ] `./tools/quality/gate.sh full` exits 0.
- [ ] `plans/README.md` status row updated.
