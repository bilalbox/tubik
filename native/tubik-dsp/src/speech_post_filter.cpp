#include "speech_post_filter.h"

#include <algorithm>
#include <cmath>
#include <cstring>

#include "pffft.h"

namespace tubik_dsp {

namespace {
constexpr double kPi = 3.14159265358979323846;

const std::array<float, SpeechPostFilter::kFftSize>& window_512() noexcept {
    static const std::array<float, SpeechPostFilter::kFftSize> kWin = [] {
        std::array<float, SpeechPostFilter::kFftSize> w{};
        for (int n = 0; n < SpeechPostFilter::kFftSize; ++n) {
            w[n] = static_cast<float>(
                std::sin(kPi * (static_cast<double>(n) + 0.5) / SpeechPostFilter::kFftSize));
        }
        return w;
    }();
    return kWin;
}
}  // namespace

void SpeechPostFilter::Biquad::process_into(const float* input, float* output) noexcept {
    float lx1 = x1;
    float lx2 = x2;
    float ly1 = y1;
    float ly2 = y2;
    for (int i = 0; i < kHopSize; ++i) {
        const float x = input[i];
        const float y = b0 * x + b1 * lx1 + b2 * lx2 - a1 * ly1 - a2 * ly2;
        lx2 = lx1;
        lx1 = x;
        ly2 = ly1;
        ly1 = y;
        output[i] = y;
    }
    x1 = lx1;
    x2 = lx2;
    y1 = ly1;
    y2 = ly2;
}

void SpeechPostFilter::Biquad::process_in_place(float* buffer) noexcept {
    process_into(buffer, buffer);
}

void SpeechPostFilter::Biquad::reset() noexcept {
    x1 = 0.0f;
    x2 = 0.0f;
    y1 = 0.0f;
    y2 = 0.0f;
}

SpeechPostFilter::Biquad SpeechPostFilter::create_high_pass(
    int sample_rate,
    double cutoff_hz) noexcept {
    const double w0 = 2.0 * kPi * cutoff_hz / static_cast<double>(sample_rate);
    const double cos_w0 = std::cos(w0);
    const double alpha = std::sin(w0) / std::sqrt(2.0);
    const double a0 = 1.0 + alpha;
    Biquad b;
    b.b0 = static_cast<float>((1.0 + cos_w0) / 2.0 / a0);
    b.b1 = static_cast<float>(-(1.0 + cos_w0) / a0);
    b.b2 = static_cast<float>((1.0 + cos_w0) / 2.0 / a0);
    b.a1 = static_cast<float>(-2.0 * cos_w0 / a0);
    b.a2 = static_cast<float>((1.0 - alpha) / a0);
    return b;
}

SpeechPostFilter::Biquad SpeechPostFilter::create_low_pass(
    int sample_rate,
    double cutoff_hz) noexcept {
    const double w0 = 2.0 * kPi * cutoff_hz / static_cast<double>(sample_rate);
    const double cos_w0 = std::cos(w0);
    const double alpha = std::sin(w0) / std::sqrt(2.0);
    const double a0 = 1.0 + alpha;
    Biquad b;
    b.b0 = static_cast<float>((1.0 - cos_w0) / 2.0 / a0);
    b.b1 = static_cast<float>((1.0 - cos_w0) / a0);
    b.b2 = static_cast<float>((1.0 - cos_w0) / 2.0 / a0);
    b.a1 = static_cast<float>(-2.0 * cos_w0 / a0);
    b.a2 = static_cast<float>((1.0 - alpha) / a0);
    return b;
}

float SpeechPostFilter::compute_mask_ratio(float x_mag, float y_mag) noexcept {
    const float ratio = std::clamp(y_mag / (x_mag + 1e-7f), 0.0f, 1.0f);
    if (ratio < kMaskFloor) return 0.0f;
    if (ratio < kMaskKnee) {
        const float norm = (ratio - kMaskFloor) / (kMaskKnee - kMaskFloor);
        return norm * norm;
    }
    return 1.0f;
}

SpeechPostFilter::SpeechPostFilter(int sample_rate, int model_delay_samples)
    : fft_setup_(pffft_new_setup(kFftSize, PFFFT_REAL)),
      pre_high_pass_(create_high_pass(sample_rate, kBandLowHz)),
      post_high_pass_(create_high_pass(sample_rate, kBandLowHz)),
      post_low_pass_(create_low_pass(
          sample_rate,
          std::min(kBandHighHz, kMaxNyquistFraction * static_cast<double>(sample_rate)))),
      min_bin_(std::max(1, static_cast<int>((kMaskLowHz * kFftSize) / sample_rate))),
      max_bin_(std::min(kNumBins - 1, static_cast<int>((kMaskHighHz * kFftSize) / sample_rate))),
      aligned_frame_start_(
          (kHistoryHops - 1) * kHopSize - std::clamp(model_delay_samples, 0, kHopSize + kSubHop)) {
    smoothed_gain_.fill(1.0f);
}

SpeechPostFilter::~SpeechPostFilter() {
    if (fft_setup_ != nullptr) {
        pffft_destroy_setup(fft_setup_);
        fft_setup_ = nullptr;
    }
}

const float* SpeechPostFilter::pre_filter_input(const float* hop) noexcept {
    pre_high_pass_.process_into(hop, pre_filtered_buf_.data());
    return pre_filtered_buf_.data();
}

void SpeechPostFilter::advance_delay_only(
    const float* current_input_hop,
    const float* enhanced_hop) noexcept {
    ola_tail_.fill(0.0f);
    push_input(current_input_hop);
    std::memcpy(prev_enhanced_tail_.data(), enhanced_hop + kSubHop, kSubHop * sizeof(float));
}

void SpeechPostFilter::push_input(const float* hop) noexcept {
    std::memmove(
        input_history_.data(),
        input_history_.data() + kHopSize,
        static_cast<size_t>((kHistoryHops - 1) * kHopSize) * sizeof(float));
    std::memcpy(
        input_history_.data() + (kHistoryHops - 1) * kHopSize,
        hop,
        kHopSize * sizeof(float));
}

float* SpeechPostFilter::apply_spectral_filter(
    const float* current_input_hop,
    const float* enhanced_hop) noexcept {
    push_input(current_input_hop);

    std::memcpy(
        in_frame0_.data(),
        input_history_.data() + aligned_frame_start_ - kSubHop,
        kFftSize * sizeof(float));
    std::memcpy(enh_frame0_.data(), prev_enhanced_tail_.data(), kSubHop * sizeof(float));
    std::memcpy(enh_frame0_.data() + kSubHop, enhanced_hop, kSubHop * sizeof(float));
    compute_masked_subframe(in_frame0_.data(), enh_frame0_.data(), sub_out0_.data());

    std::memcpy(
        in_frame1_.data(),
        input_history_.data() + aligned_frame_start_,
        kFftSize * sizeof(float));
    compute_masked_subframe(in_frame1_.data(), enhanced_hop, sub_out1_.data());

    const auto& win = window_512();
    constexpr float kInvN = 1.0f / static_cast<float>(kFftSize);
    for (int i = 0; i < kSubHop; ++i) {
        const float w0 = win[i] * kInvN;
        const float w1 = win[kSubHop + i] * kInvN;
        const float f0_first = sub_out0_[i] * w0;
        const float f0_second = sub_out0_[kSubHop + i] * w1;
        const float f1_first = sub_out1_[i] * w0;
        const float f1_second = sub_out1_[kSubHop + i] * w1;
        out_hop_buf_[i] = ola_tail_[i] + f0_first;
        out_hop_buf_[kSubHop + i] = f0_second + f1_first;
        ola_tail_[i] = f1_second;
    }

    std::memcpy(prev_enhanced_tail_.data(), enhanced_hop + kSubHop, kSubHop * sizeof(float));

    post_high_pass_.process_in_place(out_hop_buf_.data());
    post_low_pass_.process_in_place(out_hop_buf_.data());
    return out_hop_buf_.data();
}

void SpeechPostFilter::compute_masked_subframe(
    const float* in_frame,
    const float* enh_frame,
    float* out_subframe) noexcept {
    const auto& win = window_512();
    for (int i = 0; i < kFftSize; ++i) {
        fft_in_[i] = in_frame[i] * win[i];
    }
    pffft_transform_ordered(
        fft_setup_,
        fft_in_.data(),
        fft_spec_in_.data(),
        fft_work_.data(),
        PFFFT_FORWARD);

    for (int i = 0; i < kFftSize; ++i) {
        fft_in_[i] = enh_frame[i] * win[i];
    }
    pffft_transform_ordered(
        fft_setup_,
        fft_in_.data(),
        fft_spec_enh_.data(),
        fft_work_.data(),
        PFFFT_FORWARD);

    constexpr int kHalfN = kFftSize / 2;
    if (max_bin_ == kHalfN) {
        const float x_mag = std::abs(fft_spec_in_[1]);
        const float y_mag = std::abs(fft_spec_enh_[1]);
        raw_mask_[kHalfN] = compute_mask_ratio(x_mag, y_mag);
    }

    for (int k = 1; k < kHalfN; ++k) {
        if (k >= min_bin_ && k <= max_bin_) {
            const float in_re = fft_spec_in_[2 * k];
            const float in_im = fft_spec_in_[2 * k + 1];
            const float enh_re = fft_spec_enh_[2 * k];
            const float enh_im = fft_spec_enh_[2 * k + 1];
            const float x_mag = std::sqrt(in_re * in_re + in_im * in_im);
            const float y_mag = std::sqrt(enh_re * enh_re + enh_im * enh_im);
            raw_mask_[k] = compute_mask_ratio(x_mag, y_mag);
        }
    }

    for (int k = 0; k < kNumBins; ++k) {
        float target = 0.0f;
        if (k >= min_bin_ && k <= max_bin_) {
            const int left_idx = std::max(k - 1, min_bin_);
            const int right_idx = std::min(k + 1, max_bin_);
            target = 0.25f * raw_mask_[left_idx] + 0.50f * raw_mask_[k] + 0.25f * raw_mask_[right_idx];
        }
        const float alpha = (target > smoothed_gain_[k]) ? 0.65f : 0.35f;
        const float g = alpha * target + (1.0f - alpha) * smoothed_gain_[k];
        smoothed_gain_[k] = g;

        if (k == 0) {
            fft_spec_enh_[0] *= g;
        } else if (k == kHalfN) {
            fft_spec_enh_[1] *= g;
        } else {
            fft_spec_enh_[2 * k] *= g;
            fft_spec_enh_[2 * k + 1] *= g;
        }
    }

    pffft_transform_ordered(
        fft_setup_,
        fft_spec_enh_.data(),
        out_subframe,
        fft_work_.data(),
        PFFFT_BACKWARD);
}

void SpeechPostFilter::reset() noexcept {
    pre_high_pass_.reset();
    post_high_pass_.reset();
    post_low_pass_.reset();
    input_history_.fill(0.0f);
    prev_enhanced_tail_.fill(0.0f);
    ola_tail_.fill(0.0f);
    smoothed_gain_.fill(1.0f);
    raw_mask_.fill(0.0f);
}

}  // namespace tubik_dsp
