#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <memory>

#include "audio_resampler.h"
#include "ort_session.h"

namespace tubik_dsp {

struct GainPair {
    float start_gain = 1.0f;
    float end_gain = 1.0f;
};

class SpeechGate {
public:
    virtual ~SpeechGate() = default;

    virtual bool is_loaded() const noexcept = 0;
    virtual int prepare(int sample_rate, int hop_size) noexcept = 0;
    virtual GainPair process_hop(
        const float* hop,
        int hop_size,
        int sample_rate,
        float frame_ratio) noexcept = 0;
    virtual void reset() noexcept = 0;
};

class SileroVadGate final : public SpeechGate {
public:
    static std::unique_ptr<SileroVadGate> create(
        const void* model_data,
        size_t model_size,
        int intra_op_threads = 1,
        bool enable_xnnpack = true);

    ~SileroVadGate() override;

    SileroVadGate(const SileroVadGate&) = delete;
    SileroVadGate& operator=(const SileroVadGate&) = delete;

    bool is_loaded() const noexcept override { return is_loaded_; }
    int prepare(int sample_rate, int hop_size) noexcept override;
    GainPair process_hop(
        const float* hop,
        int hop_size,
        int sample_rate,
        float frame_ratio) noexcept override;
    void reset() noexcept override;

    float last_speech_prob() const noexcept { return last_speech_prob_; }

private:
    static constexpr int kDefaultSampleRate = 48000;
    static constexpr int kDefaultHopSize = 512;
    static constexpr int64_t kSampleRate16k = 16000;
    static constexpr int kFrame16k = 512;
    static constexpr int kContext16k = 64;
    static constexpr size_t kStateSize = 2U * 1U * 128U;

    static constexpr float kSpeechOnsetProb = 0.42f;
    static constexpr float kSpeechContinueProb = 0.25f;
    static constexpr float kMinSpeechRms = 0.003f;
    static constexpr float kMinEnhancementRatioForOnset = 0.18f;

    static constexpr double kLookaheadMs = 43.0;
    static constexpr double kHangoverMs = 128.0;
    static constexpr double kAttackMs = 19.4;
    static constexpr double kReleaseMs = 59.3;

    struct Timing {
        int lookahead_hops = 1;
        int hangover_hops = 2;
        float attack_step = 1.0f;
        float release_step = 1.0f;

        void configure(int sample_rate, int hop_size) noexcept;
    };

    SileroVadGate() = default;
    bool init(const void* model_data, size_t model_size, int intra_op_threads, bool enable_xnnpack);
    void push_vad_sample_16k(float sample) noexcept;
    float run_vad_frame_16k() noexcept;
    GainPair update_gain_state(float rms, float frame_ratio) noexcept;
    static float step_gain(float current, float target, float attack_step, float release_step) noexcept;

    Timing timing_;
    std::unique_ptr<OrtSessionWrapper> session_;
    std::unique_ptr<AudioResampler> resampler_;

    std::array<float, kContext16k> context_16k_{};
    std::array<float, kFrame16k> frame_16k_accumulator_{};
    int frame_16k_fill_ = 0;

    std::array<float, kContext16k + kFrame16k> input_buf_{};
    int64_t sr_scalar_ = kSampleRate16k;
    float output_prob_ = 0.0f;
    std::array<float, kStateSize> state_banks_[2]{};

    OrtValue* input_val_ = nullptr;
    OrtValue* sr_val_ = nullptr;
    OrtValue* output_val_ = nullptr;
    OrtValue* state_vals_[2] = {nullptr, nullptr};
    OrtIoBinding* bindings_[2] = {nullptr, nullptr};
    int active_bank_ = 0;

    float last_speech_prob_ = 0.0f;
    int hangover_hops_ = 0;
    float current_gain_ = 0.0f;
    bool is_loaded_ = false;
};

}  // namespace tubik_dsp
