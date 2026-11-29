# Music Removal runs in a cross-platform C++17 DSP library behind a C ABI

The realtime **Music Removal** DSP pipeline (`FastEnhancer` 16 kHz Small/Tiny via ONNX Runtime C API, `Silero VAD` lookahead gate, 512-point overlap-add spectral Wiener post-filter, 8th-order Butterworth streaming resampler, **Overload Mute** throughput monitor, fallback downshift, click-free silence fade-in, and end-of-stream drain) moves into a standalone C++17 library (`native/tubik-dsp`) exposing a player-agnostic pure C ABI (`tubik_dsp.h`).

- **Android host:** Keeps AndroidX Media3/ExoPlayer and invokes `libtubik_dsp.so` via a thin 1-call-per-buffer JNI bridge inside `MusicRemovalAudioProcessor`.
- **Desktop host (later):** Pairs with `libmpv` via a built-in FFmpeg `libavfilter` linked directly against `tubik-dsp`, compensating the 64 ms algorithmic latency via PTS offset and enforcing fail-closed silence inline.

## Considered options

- **Keep the DSP in Kotlin/JVM only.** Rejected: cannot plug inline into `libmpv` without a C/FFmpeg bridge, keeps three JNI crossings and ART wrapper allocations per 32 ms hop on Android, and forces dual-language DSP maintenance for non-JVM hosts.
- **Rust library behind a C ABI.** Rejected for now: introduces a second native toolchain (`rustup`, `cargo-ndk`, Cargo lockfiles and vulnerability scanning, and cross-targets) when Tubik already builds C++17 with NDK 28 + CMake 3.22 (`app/src/main/cpp/CMakeLists.txt`), consumes `onnxruntime-android`'s C headers/library via Gradle Prefab, scans `c-cpp` in `.github/workflows/codeql.yml`, and targets FFmpeg's C `libavfilter`.
- **Fork FreeTube (Electron + Web Audio `AudioWorklet` + `onnxruntime-web`).** Rejected: creates permanent dual-stack DSP and product drift across Kotlin/Android and JS/Vue/Electron, adds Electron RAM and ring-buffer overhead, and lacks automatic video delay compensation for Web Audio algorithmic latency.

## Consequences

- Single DSP source of truth across Android and future desktop targets, preserving all [ADR-0002](0002-mute-not-music-speech-only-removal.md) invariants (16 kHz mono, 64 ms latency, 1.5× speed cap, fail-closed **Overload Mute**, and silence fade-in on enable or recovery).
- Zero per-hop heap allocations, pointer-swapped ORT `IoBinding` cache tensors, NEON/AVX SIMD FFT (`pffft`), and lower p95/p99 hop latency jitter on low-end Android hardware.
- Kept in a separate CMake target from `tubik_native.cpp` (which disables vectorization for an NDK r28 clang miscompile on its slot-decode loop) so `tubik-dsp` compiles with full optimization and SIMD, guarded by golden-waveform numerical parity tests and ASan/UBSan in CI and `gate.sh full`.
