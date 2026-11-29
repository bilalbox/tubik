#include "silero_vad_gate.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace tubik_dsp {

void SileroVadGate::Timing::configure(int sample_rate, int hop_size) noexcept {
    const double hop_ms = 1000.0 * static_cast<double>(hop_size) / static_cast<double>(sample_rate);
    lookahead_hops = std::max(1, static_cast<int>(std::floor(kLookaheadMs / hop_ms + 0.5)));
    hangover_hops =
        std::max(1, static_cast<int>(std::floor(kHangoverMs / hop_ms + 0.5))) + lookahead_hops;
    attack_step = std::min(1.0f, static_cast<float>(hop_ms / kAttackMs));
    release_step = std::min(1.0f, static_cast<float>(hop_ms / kReleaseMs));
}

SileroVadGate::~SileroVadGate() {
    const OrtApi* api = ort_api();
    if (api != nullptr) {
        for (int b = 0; b < 2; ++b) {
            if (bindings_[b] != nullptr) {
                api->ReleaseIoBinding(bindings_[b]);
                bindings_[b] = nullptr;
            }
            if (state_vals_[b] != nullptr) {
                api->ReleaseValue(state_vals_[b]);
                state_vals_[b] = nullptr;
            }
        }
        if (input_val_ != nullptr) {
            api->ReleaseValue(input_val_);
            input_val_ = nullptr;
        }
        if (sr_val_ != nullptr) {
            api->ReleaseValue(sr_val_);
            sr_val_ = nullptr;
        }
        if (output_val_ != nullptr) {
            api->ReleaseValue(output_val_);
            output_val_ = nullptr;
        }
    }
}

std::unique_ptr<SileroVadGate> SileroVadGate::create(
    const void* model_data,
    size_t model_size,
    int intra_op_threads,
    bool enable_xnnpack) {
    std::unique_ptr<SileroVadGate> gate(new SileroVadGate());
    gate->timing_.configure(kDefaultSampleRate, kDefaultHopSize);
    if (!gate->init(model_data, model_size, intra_op_threads, enable_xnnpack)) {
        return nullptr;
    }
    return gate;
}

bool SileroVadGate::init(
    const void* model_data,
    size_t model_size,
    int intra_op_threads,
    bool enable_xnnpack) {
    session_ = OrtSessionWrapper::create_from_memory(
        model_data, model_size, intra_op_threads, enable_xnnpack);
    if (session_ == nullptr) return false;
    if (session_->outputs().size() < 2) return false;

    const char* out_prob_name = session_->outputs()[0].name.c_str();
    const char* out_state_name = session_->outputs()[1].name.c_str();

    const int64_t in_shape[2] = {1, kContext16k + kFrame16k};
    const int64_t out_shape[2] = {1, 1};
    const int64_t state_shape[3] = {2, 1, 128};

    input_val_ = session_->create_float_tensor(input_buf_.data(), input_buf_.size(), in_shape, 2);
    sr_val_ = session_->create_int64_tensor(&sr_scalar_, 1, nullptr, 0);
    output_val_ = session_->create_float_tensor(&output_prob_, 1, out_shape, 2);
    if (input_val_ == nullptr || sr_val_ == nullptr || output_val_ == nullptr) return false;

    for (int b = 0; b < 2; ++b) {
        state_vals_[b] =
            session_->create_float_tensor(state_banks_[b].data(), kStateSize, state_shape, 3);
        if (state_vals_[b] == nullptr) return false;
    }

    const OrtApi* api = ort_api();
    for (int b = 0; b < 2; ++b) {
        if (!ort_ok(api->CreateIoBinding(session_->session(), &bindings_[b])) ||
            bindings_[b] == nullptr) {
            return false;
        }
        const int out_bank = b ^ 1;
        if (!ort_ok(api->BindInput(bindings_[b], "input", input_val_)) ||
            !ort_ok(api->BindInput(bindings_[b], "state", state_vals_[b])) ||
            !ort_ok(api->BindInput(bindings_[b], "sr", sr_val_)) ||
            !ort_ok(api->BindOutput(bindings_[b], out_prob_name, output_val_)) ||
            !ort_ok(api->BindOutput(bindings_[b], out_state_name, state_vals_[out_bank]))) {
            return false;
        }
    }

    is_loaded_ = true;
    return true;
}

int SileroVadGate::prepare(int sample_rate, int hop_size) noexcept {
    if (sample_rate > 0 && hop_size > 0) {
        timing_.configure(sample_rate, hop_size);
        if (sample_rate != static_cast<int>(kSampleRate16k)) {
            if (resampler_ == nullptr || resampler_->from_rate() != sample_rate) {
                resampler_.reset(
                    new AudioResampler(sample_rate, static_cast<int>(kSampleRate16k)));
            }
        }
    }
    return timing_.lookahead_hops;
}

GainPair SileroVadGate::process_hop(
    const float* hop,
    int hop_size,
    int sample_rate,
    float frame_ratio) noexcept {
    if (!is_loaded_ || hop == nullptr || hop_size <= 0 || sample_rate <= 0) {
        return GainPair{1.0f, 1.0f};
    }

    double sum_sq = 0.0;
    for (int i = 0; i < hop_size; ++i) {
        const double s = static_cast<double>(hop[i]);
        sum_sq += s * s;
    }

    if (sample_rate == static_cast<int>(kSampleRate16k)) {
        for (int i = 0; i < hop_size; ++i) {
            push_vad_sample_16k(hop[i]);
        }
    } else {
        if (resampler_ == nullptr || resampler_->from_rate() != sample_rate) {
            resampler_.reset(new AudioResampler(sample_rate, static_cast<int>(kSampleRate16k)));
        }
        const int count = resampler_->resample(hop, hop_size);
        const float* samples_16k = resampler_->output_buffer();
        for (int i = 0; i < count; ++i) {
            push_vad_sample_16k(samples_16k[i]);
        }
    }

    const float rms = static_cast<float>(std::sqrt(sum_sq / static_cast<double>(hop_size)));
    return update_gain_state(rms, frame_ratio);
}

void SileroVadGate::push_vad_sample_16k(float sample) noexcept {
    frame_16k_accumulator_[frame_16k_fill_++] = std::clamp(sample, -1.0f, 1.0f);
    if (frame_16k_fill_ == kFrame16k) {
        last_speech_prob_ = run_vad_frame_16k();
        frame_16k_fill_ = 0;
    }
}

float SileroVadGate::run_vad_frame_16k() noexcept {
    if (!is_loaded_) return 1.0f;

    std::memcpy(input_buf_.data(), context_16k_.data(), kContext16k * sizeof(float));
    std::memcpy(
        input_buf_.data() + kContext16k,
        frame_16k_accumulator_.data(),
        kFrame16k * sizeof(float));
    std::memcpy(
        context_16k_.data(),
        frame_16k_accumulator_.data() + (kFrame16k - kContext16k),
        kContext16k * sizeof(float));

    if (!ort_ok(ort_api()->RunWithBinding(
            session_->session(), nullptr, bindings_[active_bank_]))) {
        return 0.0f;
    }
    active_bank_ ^= 1;
    return output_prob_;
}

GainPair SileroVadGate::update_gain_state(float rms, float frame_ratio) noexcept {
    const bool speech_active =
        (last_speech_prob_ >= kSpeechOnsetProb) &&
        (rms >= kMinSpeechRms) &&
        (frame_ratio >= kMinEnhancementRatioForOnset);

    const bool speech_continuing =
        (last_speech_prob_ >= kSpeechContinueProb) &&
        (rms >= kMinSpeechRms * 0.5f);

    if (speech_active) {
        hangover_hops_ = timing_.hangover_hops;
    } else if (speech_continuing && hangover_hops_ > 0) {
        hangover_hops_ = std::max(hangover_hops_, timing_.hangover_hops / 2);
    } else if (hangover_hops_ > 0) {
        hangover_hops_--;
    }

    const float start_gain = current_gain_;
    const float target_gain = (speech_active || hangover_hops_ > 0) ? 1.0f : 0.0f;
    current_gain_ =
        step_gain(current_gain_, target_gain, timing_.attack_step, timing_.release_step);
    return GainPair{start_gain, current_gain_};
}

float SileroVadGate::step_gain(
    float current,
    float target,
    float attack_step,
    float release_step) noexcept {
    if (target > current) return std::min(current + attack_step, target);
    if (target < current) return std::max(current - release_step, target);
    return current;
}

void SileroVadGate::reset() noexcept {
    context_16k_.fill(0.0f);
    frame_16k_fill_ = 0;
    if (resampler_ != nullptr) {
        resampler_->reset();
    }
    last_speech_prob_ = 0.0f;
    hangover_hops_ = 0;
    current_gain_ = 0.0f;
    state_banks_[0].fill(0.0f);
    state_banks_[1].fill(0.0f);
    active_bank_ = 0;
}

}  // namespace tubik_dsp
