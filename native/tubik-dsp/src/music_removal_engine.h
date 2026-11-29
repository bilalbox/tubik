#pragma once

#include <cstdint>
#include <functional>
#include <memory>
#include <vector>

#include "audio_resampler.h"
#include "fastenhancer_model.h"
#include "silero_vad_gate.h"
#include "speech_post_filter.h"

namespace tubik_dsp {

struct EngineConfig {
    int64_t (*nano_time_fn)(void*) = nullptr;
    void* clock_user_data = nullptr;
    void (*overload_fn)(double, void*) = nullptr;
    void* overload_user_data = nullptr;
    int overload_sustain_hops = 0;
    int downshift_sustain_hops = 0;
    bool enable_post_filter = true;
    bool require_vad_gate = true;
};

struct HopOutput {
    const float* samples = nullptr;
    int valid_samples = 0;
    bool is_muted = false;
    bool starts_from_silence = false;
};

struct EngineTelemetry {
    uint64_t total_hops_processed = 0;
    uint64_t overload_mute_count = 0;
    uint64_t downshift_count = 0;
    double last_hop_elapsed_ms = 0.0;
    double ema_hop_elapsed_ms = 0.0;
    double worst_hop_elapsed_ms = 0.0;
    double realtime_multiplier = 0.0;
};

class MusicRemovalEngine {
public:
    static constexpr int kDefaultSampleRate = 48000;
    static constexpr int kDefaultHopSize = 512;
    static constexpr float kMaxSpeedWithMusicRemoval = 1.5f;
    static constexpr float kMinPlaybackSpeed = 0.25f;
    static constexpr double kOverloadHeadroomFactor = 1.2;

    MusicRemovalEngine(
        std::unique_ptr<SpeechModel> primary_model,
        std::unique_ptr<SpeechModel> fallback_model,
        std::unique_ptr<SpeechGate> vad_gate,
        EngineConfig config = EngineConfig{});

    ~MusicRemovalEngine() = default;

    MusicRemovalEngine(const MusicRemovalEngine&) = delete;
    MusicRemovalEngine& operator=(const MusicRemovalEngine&) = delete;

    int sample_rate() const noexcept { return sample_rate_; }
    int hop_size() const noexcept { return hop_size_; }
    int latency_samples() const noexcept;
    bool is_muted_for_overload() const noexcept { return overload_.is_muted; }
    bool is_using_fallback_model() const noexcept { return is_using_fallback_; }
    bool is_primary_loaded() const noexcept {
        return primary_model_ != nullptr && primary_model_->is_loaded();
    }
    bool is_vad_loaded() const noexcept {
        return vad_gate_ != nullptr && vad_gate_->is_loaded();
    }
    bool xnnpack_enabled() const noexcept {
        const SpeechModel* m = is_using_fallback_ ? fallback_model_.get() : primary_model_.get();
        return m != nullptr && m->xnnpack_enabled();
    }

    void set_playback_speed(float speed) noexcept { playback_speed_ = speed; }
    float playback_speed() const noexcept { return playback_speed_; }

    static double required_processing_rate(float playback_speed) noexcept;
    static float clamp_playback_speed(float speed, bool music_removal_enabled) noexcept;

    /** Processes one [hop_size()] float hop synchronously. */
    HopOutput process_hop(const float* hop, bool enabled, int previous_enabled = -1) noexcept;

    /**
     * Processes the zero-padded [final_hop] with [valid_samples], then feeds silence until
     * [valid_samples] + latency_samples() have been emitted. Stops if [emit] returns false.
     */
    template <typename EmitFn>
    void drain_end_of_stream(
        const float* final_hop,
        int valid_samples,
        bool enabled,
        int previous_enabled,
        EmitFn&& emit) noexcept;

    void reset() noexcept;

    EngineTelemetry telemetry() const noexcept { return telemetry_; }

private:
    class ProcessingStage {
    public:
        virtual ~ProcessingStage() = default;
        virtual int latency_samples() const noexcept = 0;
        virtual double hop_duration_ns() const noexcept = 0;
        virtual bool process(const float* hop, float* out_hop) noexcept = 0;
        virtual void reset() noexcept = 0;
    };

    class GateLookahead {
    public:
        GateLookahead(int hops, int hop_size);
        const float* delay_input(const float* hop) noexcept;
        const float* delay_enhanced(const float* hop) noexcept;
        void advance() noexcept;
        void reset() noexcept;
        int hops() const noexcept { return hops_; }

    private:
        int hops_;
        int hop_size_;
        std::vector<float> input_ring_;
        std::vector<float> enhanced_ring_;
        std::vector<float> delayed_input_;
        std::vector<float> delayed_enhanced_;
        int slot_ = 0;
    };

    class SpeechStage final : public ProcessingStage {
    public:
        SpeechStage(SpeechModel* model, SpeechGate* gate, bool enable_post_filter);
        int latency_samples() const noexcept override { return latency_samples_; }
        double hop_duration_ns() const noexcept override { return hop_duration_ns_; }
        bool process(const float* hop, float* out_hop) noexcept override;
        void reset() noexcept override;

    private:
        bool process_with_post_filter(const float* hop, float* out_hop) noexcept;
        bool process_without_post_filter(const float* hop, float* out_hop) noexcept;
        static float compute_frame_ratio(
            const float* input,
            int input_len,
            const float* enhanced_hop,
            int hop_size) noexcept;
        static void apply_gain_ramp(
            float* samples,
            int count,
            float start_gain,
            float end_gain) noexcept;

        SpeechModel* model_;
        SpeechGate* vad_gate_;
        int sample_rate_;
        int hop_size_;
        std::unique_ptr<SpeechPostFilter> post_filter_;
        std::unique_ptr<GateLookahead> gate_lookahead_;
        int latency_samples_ = 0;
        double hop_duration_ns_ = 0.0;
        std::vector<float> input_history_;
        std::vector<float> raw_enhanced_;
        int aligned_input_start_ = 0;
    };

    class GeometryAdaptedStage final : public ProcessingStage {
    public:
        GeometryAdaptedStage(
            int external_rate,
            int external_hop_size,
            int internal_rate,
            int internal_hop_size,
            std::unique_ptr<ProcessingStage> delegate);
        int latency_samples() const noexcept override { return latency_samples_; }
        double hop_duration_ns() const noexcept override { return hop_duration_ns_; }
        bool process(const float* hop, float* out_hop) noexcept override;
        void reset() noexcept override;

    private:
        void push_fifo(const float* src, int count) noexcept;
        void pop_fifo_into(float* dest, int count) noexcept;

        int external_hop_size_;
        int internal_hop_size_;
        std::unique_ptr<ProcessingStage> delegate_;
        AudioResampler in_resampler_;
        AudioResampler out_resampler_;
        std::vector<float> internal_hop_buf_;
        std::vector<float> internal_out_buf_;
        int internal_hop_fill_ = 0;
        std::vector<float> out_fifo_;
        int fifo_read_ = 0;
        int fifo_write_ = 0;
        int fifo_size_ = 0;
        int latency_samples_ = 0;
        double hop_duration_ns_ = 0.0;
    };

    struct OverloadMonitor {
        bool is_muted = false;
        double ema_elapsed_ns = 0.0;
        int slow_hop_streak = 0;
        int recovery_hop_streak = 0;
        int sustain_hops = 45;
        int downshift_hops = 22;
        int recovery_hops = 1;
        double ema_alpha = 1.0;

        void apply_timing(int rate, int hop, const EngineConfig& cfg) noexcept;
        bool record_hop(
            double elapsed_ns,
            double hop_dur_ns,
            bool is_using_fallback,
            bool has_fallback,
            float playback_speed,
            const EngineConfig& cfg,
            EngineTelemetry& telemetry) noexcept;
        void mark_overload(
            double rate,
            const EngineConfig& cfg,
            EngineTelemetry& telemetry) noexcept;
        void reset_streaks_after_downshift() noexcept;
        void reset() noexcept;
    };

    void init_stages();
    int64_t now_ns() const noexcept;
    HopOutput process_disabled_hop(const float* hop, int previous_enabled) noexcept;
    bool run_model_on_hop(const float* hop, const float*& out_ptr, bool& out_muted) noexcept;
    bool execute_stage(
        ProcessingStage* stage,
        const float* hop,
        const float*& out_ptr,
        bool& out_muted) noexcept;
    bool try_downshift_to_fallback() noexcept;
    bool is_gate_available() const noexcept;
    void configure_geometry(int new_rate, int new_hop);
    void on_downshifted() noexcept;
    void crossfade_from_constant(float from_val, const float* to, int size) noexcept;

    std::unique_ptr<SpeechModel> primary_model_;
    std::unique_ptr<SpeechModel> fallback_model_;
    std::unique_ptr<SpeechGate> vad_gate_;
    EngineConfig config_;
    OverloadMonitor overload_;
    EngineTelemetry telemetry_;

    std::unique_ptr<ProcessingStage> primary_stage_;
    std::unique_ptr<ProcessingStage> fallback_stage_;

    int sample_rate_ = kDefaultSampleRate;
    int hop_size_ = kDefaultHopSize;
    float playback_speed_ = 1.0f;
    bool is_using_fallback_ = false;
    bool has_processed_hops_ = false;

    std::vector<float> silent_hop_;
    std::vector<float> processed_buf_;
    std::vector<float> crossfade_buf_;
    std::vector<float> eos_padding_;

    float last_processed_sample_ = 0.0f;
    bool emitted_mute_ = false;
    bool pending_fallback_crossfade_ = false;
};

template <typename EmitFn>
void MusicRemovalEngine::drain_end_of_stream(
    const float* final_hop,
    int valid_samples,
    bool enabled,
    int previous_enabled,
    EmitFn&& emit) noexcept {
    if (valid_samples <= 0 && (!enabled || latency_samples() == 0)) return;
    HopOutput output = process_hop(final_hop, enabled, previous_enabled);
    int remaining = valid_samples + (enabled ? latency_samples() : 0);
    while (remaining > 0) {
        const int count = (remaining < output.valid_samples) ? remaining : output.valid_samples;
        HopOutput chunk{
            output.samples,
            count,
            output.is_muted,
            output.starts_from_silence,
        };
        if (!emit(chunk)) return;
        remaining -= count;
        if (remaining > 0) {
            std::fill(eos_padding_.begin(), eos_padding_.end(), 0.0f);
            output = process_hop(eos_padding_.data(), enabled, enabled ? 1 : 0);
        }
    }
}

}  // namespace tubik_dsp
