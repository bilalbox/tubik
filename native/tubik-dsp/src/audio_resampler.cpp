#include "audio_resampler.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace tubik_dsp {

namespace {
constexpr double kPi = 3.14159265358979323846;
}  // namespace

void AudioResampler::ButterworthLowPass::init(int sample_rate, double cutoff_hz) noexcept {
    enabled = true;
    const double w0 = 2.0 * kPi * cutoff_hz / static_cast<double>(sample_rate);
    const double cos_w0 = std::cos(w0);
    for (int stage = 0; stage < kStages; ++stage) {
        const double q = 1.0 / (2.0 * std::cos(kPi * (2 * stage + 1) / (2.0 * kOrder)));
        const double alpha = std::sin(w0) / (2.0 * q);
        const double a0 = 1.0 + alpha;
        b0[stage] = static_cast<float>((1.0 - cos_w0) / 2.0 / a0);
        b1[stage] = static_cast<float>((1.0 - cos_w0) / a0);
        a1[stage] = static_cast<float>(-(2.0 * cos_w0) / a0);
        a2[stage] = static_cast<float>((1.0 - alpha) / a0);
    }
    reset();
}

void AudioResampler::ButterworthLowPass::process_in_place(float* buffer, int count) noexcept {
    if (!enabled) return;
    for (int stage = 0; stage < kStages; ++stage) {
        const float sb0 = b0[stage];
        const float sb1 = b1[stage];
        const float sa1 = a1[stage];
        const float sa2 = a2[stage];
        float lx1 = x1[stage];
        float lx2 = x2[stage];
        float ly1 = y1[stage];
        float ly2 = y2[stage];
        for (int i = 0; i < count; ++i) {
            const float x = buffer[i];
            const float y = sb0 * x + sb1 * lx1 + sb0 * lx2 - sa1 * ly1 - sa2 * ly2;
            lx2 = lx1;
            lx1 = x;
            ly2 = ly1;
            ly1 = y;
            buffer[i] = y;
        }
        x1[stage] = lx1;
        x2[stage] = lx2;
        y1[stage] = ly1;
        y2[stage] = ly2;
    }
}

void AudioResampler::ButterworthLowPass::reset() noexcept {
    std::memset(x1, 0, sizeof(x1));
    std::memset(x2, 0, sizeof(x2));
    std::memset(y1, 0, sizeof(y1));
    std::memset(y2, 0, sizeof(y2));
}

AudioResampler::AudioResampler(int from_rate, int to_rate)
    : from_rate_(from_rate),
      to_rate_(to_rate),
      scratch_input_(kInitialCapacity, 0.0f),
      output_buffer_(kInitialCapacity, 0.0f) {
    if (from_rate > 0 && to_rate > 0 && from_rate != to_rate) {
        const int high_rate = std::max(from_rate, to_rate);
        const int low_rate = std::min(from_rate, to_rate);
        low_pass_.init(high_rate, kCutoffFraction * static_cast<double>(low_rate));
    }
}

int AudioResampler::resample(const float* input, int in_count) {
    if (input == nullptr || in_count <= 0) return 0;
    if (from_rate_ == to_rate_ || from_rate_ <= 0 || to_rate_ <= 0) {
        ensure_output_capacity(in_count);
        std::memcpy(output_buffer_.data(), input, static_cast<size_t>(in_count) * sizeof(float));
        return in_count;
    }
    return resample_filtered(input, in_count);
}

int AudioResampler::resample_filtered(const float* input, int in_count) {
    const float* source = input;
    if (from_rate_ > to_rate_) {
        ensure_scratch_capacity(in_count);
        std::memcpy(scratch_input_.data(), input, static_cast<size_t>(in_count) * sizeof(float));
        low_pass_.process_in_place(scratch_input_.data(), in_count);
        source = scratch_input_.data();
    }

    const double step = static_cast<double>(from_rate_) / static_cast<double>(to_rate_);
    const int max_out = static_cast<int>(in_count / step) + kOutputSlackSamples;
    ensure_output_capacity(max_out);
    int out_count = 0;

    if (!has_prev_) {
        prev_sample_ = source[0];
        has_prev_ = true;
    }

    while (phase_ < static_cast<double>(in_count)) {
        const int idx = static_cast<int>(phase_);
        const float frac = static_cast<float>(phase_ - static_cast<double>(idx));
        const float s0 = (idx == 0) ? prev_sample_ : source[idx - 1];
        const float s1 = source[idx];
        output_buffer_[out_count++] = s0 + (s1 - s0) * frac;
        phase_ += step;
    }

    phase_ -= static_cast<double>(in_count);
    prev_sample_ = source[in_count - 1];

    if (to_rate_ > from_rate_) {
        low_pass_.process_in_place(output_buffer_.data(), out_count);
    }
    return out_count;
}

void AudioResampler::reset_to_silence() noexcept {
    prev_sample_ = 0.0f;
    has_prev_ = true;
    low_pass_.reset();
}

void AudioResampler::reset() noexcept {
    phase_ = 0.0;
    prev_sample_ = 0.0f;
    has_prev_ = false;
    low_pass_.reset();
}

void AudioResampler::ensure_output_capacity(int needed) {
    if (static_cast<int>(output_buffer_.size()) < needed) {
        output_buffer_.resize(static_cast<size_t>(needed) * 2U, 0.0f);
    }
}

void AudioResampler::ensure_scratch_capacity(int needed) {
    if (static_cast<int>(scratch_input_.size()) < needed) {
        scratch_input_.resize(static_cast<size_t>(needed) * 2U, 0.0f);
    }
}

}  // namespace tubik_dsp
