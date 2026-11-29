# Music Removal On-Device Benchmark & Diagnostics Harness

## Purpose

[ADR-0002](../adr/0002-mute-not-music-speech-only-removal.md) requires realtime 16 kHz mono **Music Removal** (512-sample / 32 ms hops, 1.5× max **Preferred Speed**) to sustain at least `1.5×` realtime throughput without triggering **Overload Mute**, and leaves real low-end hardware (e.g. Galaxy A56) as an open measurement gap. `MusicRemovalBenchmark` provides a deterministic, zero-asset-audio harness for both JVM smoke checks and physical Android device runs.

## Methodology

- **Synthetic input:** `MusicRemovalBenchmark.generateSyntheticSpeechNoisePcm()` generates 10 seconds (312 × 512-sample hops) of deterministic 16 kHz PCM combining modulated vowel-formant sine waves and PRNG broadband noise.
- **Metrics recorded:** `warmupMs` (geometry init + first hop), `p50HopMs`, `p95HopMs`, `p99HopMs`, `sustainedRealtimeMultiplier` (`32.0 / meanHopMs` at `1.5f` playback speed), `safeMaxSpeed` (`min(1.5, rawMultiplier * 0.85)`), and `triggeredOverloadMute`.
- **Pass threshold (ADR-0002):** `sustainedRealtimeMultiplier >= 1.5` and `triggeredOverloadMute == false` on both `fastenhancer_s_16k.onnx` (Primary) and `fastenhancer_t_16k.onnx` (Fallback) with `silero_vad.onnx`.

## Host JVM Baseline (x86_64, 2 s / 62 hops)

Measured via `./gradlew :app:testDebugUnitTest --tests "com.github.libretube.player.MusicRemovalBenchmarkTest"`:

| Model | Warmup (ms) | p50 (ms) | p95 (ms) | p99 (ms) | Sustained Multiplier | Safe Max Speed | Overload Mute |
|---|---|---|---|---|---|---|---|
| `fastenhancer_s_16k` | 436.0 | 1.44 | 2.27 | 5.15 | 20.25× | 1.5× | `false` |
| `fastenhancer_t_16k` | 25.3 | 0.56 | 1.84 | 2.34 | 43.96× | 1.5× | `false` |

## Running on a Physical Android Device

Connect the target device (e.g., Galaxy A56) via `adb` and run:

```bash
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.github.libretube.player.MusicRemovalDeviceBenchmarkTest
```

Inspect `logcat` for `MusicRemovalBench` (`Primary:` and `Fallback:` `BenchmarkReport` lines).

## Settings Diagnostics Trade-Off Memo

- **Developer instrumentation harness (chosen for now):** Zero UI clutter for parents/children, no translation strings or **Parent PIN** gating questions, and reproducible numbers in CI/local `adb` runs.
- **Optional Settings action ("Test Music Removal speed", deferred):** A 5-second diagnostic button in Settings could help users on unknown low-end devices see if their device can sustain 1.5× before hitting **Overload Mute**, at the cost of extra UI copy, localization, and keeping the Settings surface minimal. Revisit only if field reports show widespread **Overload Mute** on target devices.

## Post-Plan-023 Native C++17 `tubik-dsp` (JNI) Comparison

Measured on the same host JVM (`x86_64`, 2 s / 62 hops) via `./gradlew :app:testDebugUnitTest --tests "com.github.libretube.player.MusicRemovalBenchmarkTest"` after switching `MusicRemovalAudioProcessor` to `NativeMusicRemovalEngine` (`libtubik_dsp_jni.so`):

| Model | Backend | Warmup (ms) | p50 (ms) | p95 (ms) | p99 (ms) | Sustained Multiplier | Safe Max Speed | Overload Mute |
|---|---|---|---|---|---|---|---|---|
| `fastenhancer_s_16k` | Kotlin JVM (Plan 021) | 436.0 | 1.44 | 2.27 | 5.15 | 20.25× | 1.5× | `false` |
| `fastenhancer_s_16k` | Native `tubik-dsp` (Plan 023) | 81.4 | 0.89 | 1.17 | 1.33 | 34.69× | 1.5× | `false` |
| `fastenhancer_t_16k` | Kotlin JVM (Plan 021) | 25.3 | 0.56 | 1.84 | 2.34 | 43.96× | 1.5× | `false` |
| `fastenhancer_t_16k` | Native `tubik-dsp` (Plan 023) | 17.7 | 0.32 | 0.37 | 0.84 | 95.93× | 1.5× | `false` |

Physical Android device `connectedDebugAndroidTest` (`MusicRemovalDeviceBenchmarkTest`) and manual listening QA (seek, background/PiP switch, toggle fade-in from silence, offline playback) remain pending until a physical Android device is connected.
