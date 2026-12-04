# Music Removal runs in a cross-platform C++17 DSP library behind a C ABI

The realtime **Music Removal** DSP pipeline (`FastEnhancer` 16 kHz Small/Tiny via ONNX Runtime C API, `Silero VAD` lookahead gate, 512-point overlap-add spectral Wiener post-filter, 8th-order Butterworth streaming resampler, **Overload Mute** throughput monitor, fallback downshift, click-free silence fade-in, and end-of-stream drain) moves into a standalone C++17 library (`native/tubik-dsp`) exposing a player-agnostic pure C ABI (`tubik_dsp.h`).

- **Android host:** Keeps AndroidX Media3/ExoPlayer and invokes `libtubik_dsp.so` via a thin 1-call-per-buffer JNI bridge inside `MusicRemovalAudioProcessor`.
- **Desktop host:** JavaCV/FFmpeg decodes audio to PCM. A Kotlin pipeline sends it through `tubik-dsp` over the same JNI bridge as Android, and that pipeline is the only path to the sound device. With **Music Removal** on, only DSP output or silence can reach it. The pipeline subtracts the 64 ms algorithmic latency from the video clock while processed audio plays.

> **Amended 2026-12-02** (spike 033, [docs/design/desktop-playback.md](../design/desktop-playback.md)). The desktop host was originally "`libmpv` via a built-in FFmpeg `libavfilter` linked directly against `tubik-dsp`, with PTS-offset compensation". It changed because that needs custom FFmpeg and mpv builds on four targets, three of which can only be checked in CI. mpv's video also can't sit under Compose controls without GL interop. In the new design, fail-closed comes from the pipeline's structure, not from a filter being configured. The spike measured the delay at 65 ms against the 64 ms the engine reports, and kept DSP + decode above 1.5× realtime.

## Considered options

- **Keep the DSP in Kotlin/JVM only.** Rejected: keeps three JNI crossings and ART wrapper allocations per 32 ms hop on Android, and forces dual-language DSP maintenance for non-JVM hosts.
- **Rust library behind a C ABI.** Rejected for now: introduces a second native toolchain (`rustup`, `cargo-ndk`, Cargo lockfiles and vulnerability scanning, and cross-targets) when Tubik already builds C++17 with NDK 28 + CMake 3.22 (`app/src/main/cpp/CMakeLists.txt`), consumes `onnxruntime-android`'s C headers/library via Gradle Prefab, scans `c-cpp` in `.github/workflows/codeql.yml`, and the same C ABI serves the desktop JVM through the existing JNI bridge.
- **Fork FreeTube (Electron + Web Audio `AudioWorklet` + `onnxruntime-web`).** Rejected: creates permanent dual-stack DSP and product drift across Kotlin/Android and JS/Vue/Electron, adds Electron RAM and ring-buffer overhead, and lacks automatic video delay compensation for Web Audio algorithmic latency.

## Consequences

- Single DSP source of truth across Android and future desktop targets, preserving all [ADR-0002](0002-mute-not-music-speech-only-removal.md) invariants (16 kHz mono, 64 ms latency, 1.5× speed cap, fail-closed **Overload Mute**, and silence fade-in on enable or recovery).
- Zero per-hop heap allocations, pointer-swapped ORT `IoBinding` cache tensors, NEON/AVX SIMD FFT (`pffft`), and lower p95/p99 hop latency jitter on low-end Android hardware.
- Kept in a separate CMake target from `tubik_native.cpp` (which disables vectorization for an NDK r28 clang miscompile on its slot-decode loop) so `tubik-dsp` compiles with full optimization and SIMD, guarded by golden-waveform numerical parity tests and ASan/UBSan in CI and `gate.sh full`.
