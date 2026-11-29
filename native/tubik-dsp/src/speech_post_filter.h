#pragma once

#include <array>

struct PFFFT_Setup;

namespace tubik_dsp {

/**
 * Speech band-pass filter (100 Hz - 9000 Hz) + 512-point overlap-add spectral Wiener post-filter.
 * Zero heap allocations per hop; uses pffft for SIMD-accelerated 512-point real FFTs.
 */
class SpeechPostFilter {
public:
    static constexpr int kDefaultSampleRate = 48000;
    static constexpr int kHopSize = 512;
    static constexpr int kSubHop = 256;
    static constexpr int kOutputDelaySamples = kSubHop;
    static constexpr int kFftSize = 512;
    static constexpr int kNumBins = kFftSize / 2 + 1;

    explicit SpeechPostFilter(
        int sample_rate = kDefaultSampleRate,
        int model_delay_samples = kHopSize);
    ~SpeechPostFilter();

    SpeechPostFilter(const SpeechPostFilter&) = delete;
    SpeechPostFilter& operator=(const SpeechPostFilter&) = delete;

    /** Runs the 100 Hz pre-high-pass filter on [hop] (512 samples). Returns internal buffer. */
    const float* pre_filter_input(const float* hop) noexcept;

    /**
     * Fast-path state update when the VAD gate is completely closed (output gain = 0).
     * Advances delay buffers without running FFT/IFFT passes.
     */
    void advance_delay_only(const float* current_input_hop, const float* enhanced_hop) noexcept;

    /**
     * Applies spectral post-filtering + band-pass filtering to [enhanced_hop] using
     * [current_input_hop] as reference. Returns internal 512-sample output buffer.
     */
    float* apply_spectral_filter(const float* current_input_hop, const float* enhanced_hop) noexcept;

    void reset() noexcept;

private:
    static constexpr int kHistoryHops = 3;
    static constexpr double kBandLowHz = 100.0;
    static constexpr double kBandHighHz = 9000.0;
    static constexpr double kMaskLowHz = 95.0;
    static constexpr double kMaskHighHz = 9500.0;
    static constexpr double kMaxNyquistFraction = 0.45;
    static constexpr float kMaskFloor = 0.10f;
    static constexpr float kMaskKnee = 0.30f;

    struct Biquad {
        float b0 = 0.0f;
        float b1 = 0.0f;
        float b2 = 0.0f;
        float a1 = 0.0f;
        float a2 = 0.0f;
        float x1 = 0.0f;
        float x2 = 0.0f;
        float y1 = 0.0f;
        float y2 = 0.0f;

        void process_into(const float* input, float* output) noexcept;
        void process_in_place(float* buffer) noexcept;
        void reset() noexcept;
    };

    static Biquad create_high_pass(int sample_rate, double cutoff_hz) noexcept;
    static Biquad create_low_pass(int sample_rate, double cutoff_hz) noexcept;
    static float compute_mask_ratio(float x_mag, float y_mag) noexcept;

    void push_input(const float* hop) noexcept;
    void compute_masked_subframe(
        const float* in_frame,
        const float* enh_frame,
        float* out_subframe) noexcept;

    PFFFT_Setup* fft_setup_ = nullptr;
    Biquad pre_high_pass_;
    Biquad post_high_pass_;
    Biquad post_low_pass_;

    int min_bin_ = 1;
    int max_bin_ = kNumBins - 1;
    int aligned_frame_start_ = 0;

    std::array<float, kHistoryHops * kHopSize> input_history_{};
    std::array<float, kSubHop> prev_enhanced_tail_{};
    std::array<float, kSubHop> ola_tail_{};
    std::array<float, kNumBins> smoothed_gain_{};
    std::array<float, kNumBins> raw_mask_{};

    alignas(64) std::array<float, kHopSize> pre_filtered_buf_{};
    alignas(64) std::array<float, kHopSize> out_hop_buf_{};
    alignas(64) std::array<float, kFftSize> in_frame0_{};
    alignas(64) std::array<float, kFftSize> in_frame1_{};
    alignas(64) std::array<float, kFftSize> enh_frame0_{};
    alignas(64) std::array<float, kFftSize> fft_in_{};
    alignas(64) std::array<float, kFftSize> fft_spec_in_{};
    alignas(64) std::array<float, kFftSize> fft_spec_enh_{};
    alignas(64) std::array<float, kFftSize> fft_work_{};
    alignas(64) std::array<float, kFftSize> sub_out0_{};
    alignas(64) std::array<float, kFftSize> sub_out1_{};
};

}  // namespace tubik_dsp
