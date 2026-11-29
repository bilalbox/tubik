#pragma once

#include <vector>

namespace tubik_dsp {

/**
 * Streaming linear resampler paired with an 8th-order Butterworth low-pass filter on the
 * higher-rate side (anti-aliasing before decimation, anti-imaging after interpolation).
 */
class AudioResampler {
public:
    AudioResampler(int from_rate, int to_rate);

    int from_rate() const noexcept { return from_rate_; }
    int to_rate() const noexcept { return to_rate_; }

    /**
     * Resamples [in_count] mono samples from [input] into internal output_buffer().
     * Returns the number of samples written to output_buffer().
     */
    int resample(const float* input, int in_count);

    const float* output_buffer() const noexcept { return output_buffer_.data(); }

    /** Clears filter and previous-sample history to silence without resetting phase. */
    void reset_to_silence() noexcept;

    /** Resets phase, previous-sample history, and filter state. */
    void reset() noexcept;

private:
    static constexpr int kOrder = 8;
    static constexpr int kStages = kOrder / 2;
    static constexpr double kCutoffFraction = 0.4375;
    static constexpr int kInitialCapacity = 4096;
    static constexpr int kOutputSlackSamples = 4;

    struct ButterworthLowPass {
        bool enabled = false;
        float b0[kStages]{};
        float b1[kStages]{};
        float a1[kStages]{};
        float a2[kStages]{};
        float x1[kStages]{};
        float x2[kStages]{};
        float y1[kStages]{};
        float y2[kStages]{};

        void init(int sample_rate, double cutoff_hz) noexcept;
        void process_in_place(float* buffer, int count) noexcept;
        void reset() noexcept;
    };

    void ensure_output_capacity(int needed);
    void ensure_scratch_capacity(int needed);
    int resample_filtered(const float* input, int in_count);

    int from_rate_;
    int to_rate_;
    ButterworthLowPass low_pass_;
    double phase_ = 0.0;
    float prev_sample_ = 0.0f;
    bool has_prev_ = false;
    std::vector<float> scratch_input_;
    std::vector<float> output_buffer_;
};

}  // namespace tubik_dsp
