#include "music_removal_engine.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>

namespace tubik_dsp {

namespace {
constexpr double kOverloadSustainMs = 480.0;
constexpr double kRecoveryMs = 160.0;
constexpr double kHopCountEpsilon = 1e-6;
constexpr double kEmaTimeConstantMs = 65.6;
constexpr double kNsPerMs = 1000000.0;
constexpr double kMsPerSecond = 1000.0;
constexpr float kFrameRatioEps = 1e-6f;
constexpr float kMaxFrameRatio = 1.5f;
constexpr int kPostFilterHopSize = 512;

int hops_for_ms(double ms, double hop_ms) noexcept {
    const int n = static_cast<int>(std::ceil(ms / hop_ms - kHopCountEpsilon));
    return (n > 1) ? n : 1;
}
}  // namespace

MusicRemovalEngine::GateLookahead::GateLookahead(int hops, int hop_size)
    : hops_(hops),
      hop_size_(hop_size),
      input_ring_(static_cast<size_t>(hops) * static_cast<size_t>(hop_size), 0.0f),
      enhanced_ring_(static_cast<size_t>(hops) * static_cast<size_t>(hop_size), 0.0f),
      delayed_input_(static_cast<size_t>(hop_size), 0.0f),
      delayed_enhanced_(static_cast<size_t>(hop_size), 0.0f) {}

const float* MusicRemovalEngine::GateLookahead::delay_input(const float* hop) noexcept {
    float* slot_ptr = input_ring_.data() + static_cast<size_t>(slot_) * hop_size_;
    std::memcpy(delayed_input_.data(), slot_ptr, static_cast<size_t>(hop_size_) * sizeof(float));
    std::memcpy(slot_ptr, hop, static_cast<size_t>(hop_size_) * sizeof(float));
    return delayed_input_.data();
}

const float* MusicRemovalEngine::GateLookahead::delay_enhanced(const float* hop) noexcept {
    float* slot_ptr = enhanced_ring_.data() + static_cast<size_t>(slot_) * hop_size_;
    std::memcpy(delayed_enhanced_.data(), slot_ptr, static_cast<size_t>(hop_size_) * sizeof(float));
    std::memcpy(slot_ptr, hop, static_cast<size_t>(hop_size_) * sizeof(float));
    return delayed_enhanced_.data();
}

void MusicRemovalEngine::GateLookahead::advance() noexcept {
    slot_ = (slot_ + 1) % hops_;
}

void MusicRemovalEngine::GateLookahead::reset() noexcept {
    std::fill(input_ring_.begin(), input_ring_.end(), 0.0f);
    std::fill(enhanced_ring_.begin(), enhanced_ring_.end(), 0.0f);
    slot_ = 0;
}

MusicRemovalEngine::SpeechStage::SpeechStage(
    SpeechModel* model,
    SpeechGate* gate,
    bool enable_post_filter)
    : model_(model),
      vad_gate_(gate),
      sample_rate_(model->sample_rate()),
      hop_size_(model->hop_size()),
      hop_duration_ns_(static_cast<double>(model->hop_duration_ns())),
      input_history_(static_cast<size_t>(2 * std::max(0, hop_size_)), 0.0f),
      raw_enhanced_(static_cast<size_t>(std::max(0, hop_size_)), 0.0f),
      aligned_input_start_(std::clamp(hop_size_ - model->latency_samples(), 0, std::max(0, hop_size_))) {
    if (enable_post_filter && sample_rate_ > 0 && hop_size_ == kPostFilterHopSize) {
        post_filter_.reset(new SpeechPostFilter(sample_rate_, model->latency_samples()));
    }
    if (vad_gate_ != nullptr && hop_size_ > 0 && sample_rate_ > 0) {
        const int lookahead = vad_gate_->prepare(sample_rate_, hop_size_);
        if (lookahead > 0) {
            gate_lookahead_.reset(new GateLookahead(lookahead, hop_size_));
        }
    }
    latency_samples_ =
        model->latency_samples() +
        (post_filter_ != nullptr ? SpeechPostFilter::kOutputDelaySamples : 0) +
        (gate_lookahead_ != nullptr ? gate_lookahead_->hops() * std::max(0, hop_size_) : 0);
}

bool MusicRemovalEngine::SpeechStage::process(const float* hop, float* out_hop) noexcept {
    if (post_filter_ != nullptr) {
        return process_with_post_filter(hop, out_hop);
    }
    return process_without_post_filter(hop, out_hop);
}

bool MusicRemovalEngine::SpeechStage::process_with_post_filter(
    const float* hop,
    float* out_hop) noexcept {
    const float* pre_filtered = post_filter_->pre_filter_input(hop);
    if (!model_->process_hop(pre_filtered, raw_enhanced_.data())) {
        return false;
    }
    if (vad_gate_ == nullptr) {
        const float* pf_out = post_filter_->apply_spectral_filter(pre_filtered, raw_enhanced_.data());
        std::memcpy(out_hop, pf_out, static_cast<size_t>(hop_size_) * sizeof(float));
        return true;
    }

    std::memmove(
        input_history_.data(),
        input_history_.data() + hop_size_,
        static_cast<size_t>(hop_size_) * sizeof(float));
    std::memcpy(
        input_history_.data() + hop_size_,
        pre_filtered,
        static_cast<size_t>(hop_size_) * sizeof(float));

    const float frame_ratio = compute_frame_ratio(
        input_history_.data() + aligned_input_start_,
        static_cast<int>(input_history_.size()) - aligned_input_start_,
        raw_enhanced_.data(),
        hop_size_);
    const GainPair gain =
        vad_gate_->process_hop(raw_enhanced_.data(), hop_size_, sample_rate_, frame_ratio);

    const float* gated_input =
        (gate_lookahead_ != nullptr) ? gate_lookahead_->delay_input(pre_filtered) : pre_filtered;
    const float* gated_enhanced = (gate_lookahead_ != nullptr)
        ? gate_lookahead_->delay_enhanced(raw_enhanced_.data())
        : raw_enhanced_.data();
    if (gate_lookahead_ != nullptr) {
        gate_lookahead_->advance();
    }

    if (gain.start_gain == 0.0f && gain.end_gain == 0.0f) {
        post_filter_->advance_delay_only(gated_input, gated_enhanced);
        std::memset(out_hop, 0, static_cast<size_t>(hop_size_) * sizeof(float));
    } else {
        float* pf_out = post_filter_->apply_spectral_filter(gated_input, gated_enhanced);
        std::memcpy(out_hop, pf_out, static_cast<size_t>(hop_size_) * sizeof(float));
        if (gain.start_gain != 1.0f || gain.end_gain != 1.0f) {
            apply_gain_ramp(out_hop, hop_size_, gain.start_gain, gain.end_gain);
        }
    }
    return true;
}

bool MusicRemovalEngine::SpeechStage::process_without_post_filter(
    const float* hop,
    float* out_hop) noexcept {
    if (!model_->process_hop(hop, raw_enhanced_.data())) {
        return false;
    }
    if (vad_gate_ == nullptr) {
        std::memcpy(out_hop, raw_enhanced_.data(), static_cast<size_t>(hop_size_) * sizeof(float));
        return true;
    }

    const float frame_ratio = compute_frame_ratio(hop, hop_size_, raw_enhanced_.data(), hop_size_);
    const GainPair gain =
        vad_gate_->process_hop(raw_enhanced_.data(), hop_size_, sample_rate_, frame_ratio);
    const float* gated_enhanced = (gate_lookahead_ != nullptr)
        ? gate_lookahead_->delay_enhanced(raw_enhanced_.data())
        : raw_enhanced_.data();
    if (gate_lookahead_ != nullptr) {
        gate_lookahead_->advance();
    }

    if (gain.start_gain == 0.0f && gain.end_gain == 0.0f) {
        std::memset(out_hop, 0, static_cast<size_t>(hop_size_) * sizeof(float));
    } else {
        std::memcpy(out_hop, gated_enhanced, static_cast<size_t>(hop_size_) * sizeof(float));
        if (gain.start_gain != 1.0f || gain.end_gain != 1.0f) {
            apply_gain_ramp(out_hop, hop_size_, gain.start_gain, gain.end_gain);
        }
    }
    return true;
}

void MusicRemovalEngine::SpeechStage::reset() noexcept {
    if (model_ != nullptr) model_->reset();
    if (post_filter_ != nullptr) post_filter_->reset();
    if (gate_lookahead_ != nullptr) gate_lookahead_->reset();
    std::fill(input_history_.begin(), input_history_.end(), 0.0f);
}

float MusicRemovalEngine::SpeechStage::compute_frame_ratio(
    const float* input,
    int input_len,
    const float* enhanced_hop,
    int hop_size) noexcept {
    const int len = std::min(input_len, hop_size);
    if (len <= 0) return 0.0f;
    double in_sq = 0.0;
    double out_sq = 0.0;
    for (int i = 0; i < len; ++i) {
        const double x = static_cast<double>(input[i]);
        const double y = static_cast<double>(enhanced_hop[i]);
        in_sq += x * x;
        out_sq += y * y;
    }
    const float in_rms = static_cast<float>(std::sqrt(in_sq / static_cast<double>(len)));
    const float out_rms = static_cast<float>(std::sqrt(out_sq / static_cast<double>(len)));
    return std::clamp(out_rms / (in_rms + kFrameRatioEps), 0.0f, kMaxFrameRatio);
}

void MusicRemovalEngine::SpeechStage::apply_gain_ramp(
    float* samples,
    int count,
    float start_gain,
    float end_gain) noexcept {
    const float denom = static_cast<float>(std::max(count - 1, 1));
    for (int i = 0; i < count; ++i) {
        const float alpha = static_cast<float>(i) / denom;
        samples[i] *= start_gain + (end_gain - start_gain) * alpha;
    }
}

MusicRemovalEngine::GeometryAdaptedStage::GeometryAdaptedStage(
    int external_rate,
    int external_hop_size,
    int internal_rate,
    int internal_hop_size,
    std::unique_ptr<ProcessingStage> delegate)
    : external_hop_size_(external_hop_size),
      internal_hop_size_(internal_hop_size),
      delegate_(std::move(delegate)),
      in_resampler_(external_rate, internal_rate),
      out_resampler_(internal_rate, external_rate),
      internal_hop_buf_(static_cast<size_t>(internal_hop_size), 0.0f),
      internal_out_buf_(static_cast<size_t>(internal_hop_size), 0.0f) {
    const int cap = std::max(
        external_hop_size * 4,
        (static_cast<int>(static_cast<int64_t>(internal_hop_size) * external_rate / internal_rate) +
         16) *
            2);
    out_fifo_.assign(static_cast<size_t>(std::max(cap, external_hop_size * 2)), 0.0f);
    latency_samples_ =
        static_cast<int>(
            (static_cast<int64_t>(delegate_->latency_samples()) * external_rate) / internal_rate) +
        static_cast<int>(
            (static_cast<int64_t>(internal_hop_size) * external_rate + internal_rate - 1) /
            internal_rate);
    hop_duration_ns_ =
        static_cast<double>(static_cast<int64_t>(external_hop_size) * 1000000000LL / external_rate);
}

bool MusicRemovalEngine::GeometryAdaptedStage::process(const float* hop, float* out_hop) noexcept {
    const int in_count = in_resampler_.resample(hop, external_hop_size_);
    const float* in_buf = in_resampler_.output_buffer();
    for (int i = 0; i < in_count; ++i) {
        internal_hop_buf_[internal_hop_fill_++] = in_buf[i];
        if (internal_hop_fill_ == internal_hop_size_) {
            internal_hop_fill_ = 0;
            if (!delegate_->process(internal_hop_buf_.data(), internal_out_buf_.data())) {
                return false;
            }
            const int out_count =
                out_resampler_.resample(internal_out_buf_.data(), internal_hop_size_);
            push_fifo(out_resampler_.output_buffer(), out_count);
        }
    }
    pop_fifo_into(out_hop, external_hop_size_);
    return true;
}

void MusicRemovalEngine::GeometryAdaptedStage::push_fifo(const float* src, int count) noexcept {
    const int cap = static_cast<int>(out_fifo_.size());
    for (int i = 0; i < count; ++i) {
        if (fifo_size_ == cap) {
            fifo_read_ = (fifo_read_ + 1) % cap;
            fifo_size_--;
        }
        out_fifo_[fifo_write_] = src[i];
        fifo_write_ = (fifo_write_ + 1) % cap;
        fifo_size_++;
    }
}

void MusicRemovalEngine::GeometryAdaptedStage::pop_fifo_into(float* dest, int count) noexcept {
    const int cap = static_cast<int>(out_fifo_.size());
    const int available = std::min(fifo_size_, count);
    for (int i = 0; i < available; ++i) {
        dest[i] = out_fifo_[fifo_read_];
        fifo_read_ = (fifo_read_ + 1) % cap;
        fifo_size_--;
    }
    for (int i = available; i < count; ++i) {
        dest[i] = 0.0f;
    }
}

void MusicRemovalEngine::GeometryAdaptedStage::reset() noexcept {
    in_resampler_.reset();
    out_resampler_.reset();
    if (delegate_ != nullptr) delegate_->reset();
    internal_hop_fill_ = 0;
    fifo_read_ = 0;
    fifo_write_ = 0;
    fifo_size_ = 0;
}

void MusicRemovalEngine::OverloadMonitor::apply_timing(
    int rate,
    int hop,
    const EngineConfig& cfg) noexcept {
    const double hop_ms = kMsPerSecond * static_cast<double>(hop) / static_cast<double>(rate);
    const int sustain =
        (cfg.overload_sustain_hops > 0) ? cfg.overload_sustain_hops : hops_for_ms(kOverloadSustainMs, hop_ms);
    sustain_hops = sustain;
    downshift_hops =
        (cfg.downshift_sustain_hops > 0) ? cfg.downshift_sustain_hops : std::max(1, sustain / 2);
    recovery_hops = hops_for_ms(kRecoveryMs, hop_ms);
    ema_alpha = 1.0 - std::exp(-hop_ms / kEmaTimeConstantMs);
}

bool MusicRemovalEngine::OverloadMonitor::record_hop(
    double elapsed_ns,
    double hop_dur_ns,
    bool is_using_fallback,
    bool has_fallback,
    float playback_speed,
    const EngineConfig& cfg,
    EngineTelemetry& telemetry) noexcept {
    const double instant_rate = hop_dur_ns / elapsed_ns;
    ema_elapsed_ns = (ema_elapsed_ns <= 0.0)
        ? elapsed_ns
        : (1.0 - ema_alpha) * ema_elapsed_ns + ema_alpha * elapsed_ns;
    const double smoothed_rate = hop_dur_ns / ema_elapsed_ns;
    const double required_rate = required_processing_rate(playback_speed);

    telemetry.total_hops_processed++;
    telemetry.last_hop_elapsed_ms = elapsed_ns / kNsPerMs;
    telemetry.ema_hop_elapsed_ms = ema_elapsed_ns / kNsPerMs;
    if (telemetry.last_hop_elapsed_ms > telemetry.worst_hop_elapsed_ms) {
        telemetry.worst_hop_elapsed_ms = telemetry.last_hop_elapsed_ms;
    }
    telemetry.realtime_multiplier = smoothed_rate;

    bool request_downshift = false;
    if (instant_rate < required_rate && smoothed_rate < required_rate) {
        slow_hop_streak++;
        recovery_hop_streak = 0;
        if (!is_using_fallback && has_fallback) {
            if (slow_hop_streak >= downshift_hops) request_downshift = true;
        } else if (slow_hop_streak >= sustain_hops) {
            mark_overload(smoothed_rate, cfg, telemetry);
        }
    } else {
        slow_hop_streak = std::max(0, slow_hop_streak - 2);
        if (is_muted) {
            recovery_hop_streak++;
            if (recovery_hop_streak >= recovery_hops || sustain_hops <= 1) {
                is_muted = false;
                recovery_hop_streak = 0;
            }
        }
    }
    return request_downshift;
}

void MusicRemovalEngine::OverloadMonitor::mark_overload(
    double rate,
    const EngineConfig& cfg,
    EngineTelemetry& telemetry) noexcept {
    if (is_muted) return;
    is_muted = true;
    telemetry.overload_mute_count++;
    if (cfg.overload_fn != nullptr) {
        cfg.overload_fn(rate, cfg.overload_user_data);
    }
}

void MusicRemovalEngine::OverloadMonitor::reset_streaks_after_downshift() noexcept {
    ema_elapsed_ns = 0.0;
    slow_hop_streak = 0;
    recovery_hop_streak = 0;
}

void MusicRemovalEngine::OverloadMonitor::reset() noexcept {
    is_muted = false;
    reset_streaks_after_downshift();
}

MusicRemovalEngine::MusicRemovalEngine(
    std::unique_ptr<SpeechModel> primary_model,
    std::unique_ptr<SpeechModel> fallback_model,
    std::unique_ptr<SpeechGate> vad_gate,
    EngineConfig config)
    : primary_model_(std::move(primary_model)),
      fallback_model_(std::move(fallback_model)),
      vad_gate_(std::move(vad_gate)),
      config_(config),
      silent_hop_(kDefaultHopSize, 0.0f),
      processed_buf_(kDefaultHopSize, 0.0f),
      crossfade_buf_(kDefaultHopSize, 0.0f),
      eos_padding_(kDefaultHopSize, 0.0f) {
    overload_.apply_timing(kDefaultSampleRate, kDefaultHopSize, config_);
    init_stages();
}

void MusicRemovalEngine::init_stages() {
    if (!is_gate_available()) return;

    if (primary_model_ != nullptr && primary_model_->is_loaded()) {
        configure_geometry(primary_model_->sample_rate(), primary_model_->hop_size());
        primary_stage_.reset(new SpeechStage(
            primary_model_.get(), vad_gate_.get(), config_.enable_post_filter));
    } else if (fallback_model_ != nullptr && fallback_model_->is_loaded()) {
        configure_geometry(fallback_model_->sample_rate(), fallback_model_->hop_size());
        fallback_stage_.reset(new SpeechStage(
            fallback_model_.get(), vad_gate_.get(), config_.enable_post_filter));
        is_using_fallback_ = true;
    }
}

int MusicRemovalEngine::latency_samples() const noexcept {
    const ProcessingStage* active = is_using_fallback_ ? fallback_stage_.get() : primary_stage_.get();
    return (active != nullptr) ? active->latency_samples() : 0;
}

double MusicRemovalEngine::required_processing_rate(float playback_speed) noexcept {
    const float clamped = std::clamp(playback_speed, kMinPlaybackSpeed, kMaxSpeedWithMusicRemoval);
    return static_cast<double>(clamped) * kOverloadHeadroomFactor;
}

float MusicRemovalEngine::clamp_playback_speed(float speed, bool music_removal_enabled) noexcept {
    if (music_removal_enabled) {
        return std::min(speed, kMaxSpeedWithMusicRemoval);
    }
    return speed;
}

int64_t MusicRemovalEngine::now_ns() const noexcept {
    if (config_.nano_time_fn != nullptr) {
        return config_.nano_time_fn(config_.clock_user_data);
    }
    return std::chrono::duration_cast<std::chrono::nanoseconds>(
               std::chrono::steady_clock::now().time_since_epoch())
        .count();
}

HopOutput MusicRemovalEngine::process_hop(
    const float* hop,
    bool enabled,
    int previous_enabled) noexcept {
    if (!enabled) {
        return process_disabled_hop(hop, previous_enabled);
    }

    const bool fades_in = (previous_enabled == 0) || emitted_mute_;
    if (fades_in) {
        last_processed_sample_ = 0.0f;
    }

    const float* out_ptr = silent_hop_.data();
    bool muted = true;
    run_model_on_hop(hop, out_ptr, muted);

    const bool starts_from_silence = !muted && fades_in;
    const float* result = out_ptr;
    if (!muted && starts_from_silence) {
        crossfade_from_constant(0.0f, out_ptr, hop_size_);
        result = crossfade_buf_.data();
    }
    emitted_mute_ = muted;
    if (hop_size_ > 0) {
        last_processed_sample_ = result[hop_size_ - 1];
    }
    return HopOutput{result, hop_size_, muted, starts_from_silence};
}

HopOutput MusicRemovalEngine::process_disabled_hop(
    const float* hop,
    int previous_enabled) noexcept {
    overload_.reset();
    emitted_mute_ = false;
    const float start_sample = last_processed_sample_;
    const float* out = hop;
    if (previous_enabled == 1) {
        crossfade_from_constant(start_sample, hop, hop_size_);
        out = crossfade_buf_.data();
    }
    if (hop_size_ > 0) {
        last_processed_sample_ = out[hop_size_ - 1];
    }
    return HopOutput{out, hop_size_, false, false};
}

bool MusicRemovalEngine::run_model_on_hop(
    const float* hop,
    const float*& out_ptr,
    bool& out_muted) noexcept {
    if (!is_gate_available()) {
        overload_.mark_overload(0.0, config_, telemetry_);
        out_ptr = silent_hop_.data();
        out_muted = true;
        return false;
    }

    ProcessingStage* stage = is_using_fallback_ ? fallback_stage_.get() : primary_stage_.get();
    if (stage == nullptr && try_downshift_to_fallback()) {
        stage = fallback_stage_.get();
    }
    if (stage == nullptr) {
        overload_.mark_overload(0.0, config_, telemetry_);
        out_ptr = silent_hop_.data();
        out_muted = true;
        return false;
    }
    return execute_stage(stage, hop, out_ptr, out_muted);
}

bool MusicRemovalEngine::execute_stage(
    ProcessingStage* stage,
    const float* hop,
    const float*& out_ptr,
    bool& out_muted) noexcept {
    has_processed_hops_ = true;
    const bool was_fallback_pending = pending_fallback_crossfade_;
    pending_fallback_crossfade_ = false;

    const int64_t start_ns = now_ns();
    const bool ok = stage->process(hop, processed_buf_.data());
    const int64_t raw_elapsed = now_ns() - start_ns;
    const double elapsed_ns = static_cast<double>(raw_elapsed > 1 ? raw_elapsed : 1);

    if (!ok) {
        if (try_downshift_to_fallback()) {
            return run_model_on_hop(hop, out_ptr, out_muted);
        }
        overload_.mark_overload(0.0, config_, telemetry_);
        out_ptr = silent_hop_.data();
        out_muted = true;
        return false;
    }

    const double hop_dur_ns = stage->hop_duration_ns();
    const float start_sample = last_processed_sample_;
    const float* processed = processed_buf_.data();
    if (was_fallback_pending) {
        crossfade_from_constant(start_sample, processed, hop_size_);
        processed = crossfade_buf_.data();
    }

    const bool has_fallback = (fallback_model_ != nullptr && fallback_model_->is_loaded());
    const bool should_downshift = overload_.record_hop(
        elapsed_ns,
        hop_dur_ns,
        is_using_fallback_,
        has_fallback,
        playback_speed_,
        config_,
        telemetry_);
    if (should_downshift && !try_downshift_to_fallback()) {
        overload_.mark_overload(hop_dur_ns / elapsed_ns, config_, telemetry_);
    }

    if (overload_.is_muted) {
        out_ptr = silent_hop_.data();
        out_muted = true;
    } else {
        out_ptr = processed;
        out_muted = false;
    }
    return true;
}

bool MusicRemovalEngine::try_downshift_to_fallback() noexcept {
    if (is_using_fallback_ || !is_gate_available()) return false;
    if (fallback_model_ == nullptr || !fallback_model_->is_loaded()) return false;

    if (primary_model_ != nullptr) primary_model_->reset();
    if (vad_gate_ != nullptr) vad_gate_->reset();

    if (fallback_stage_ == nullptr) {
        std::unique_ptr<ProcessingStage> stage(new SpeechStage(
            fallback_model_.get(), vad_gate_.get(), config_.enable_post_filter));
        if (fallback_model_->sample_rate() != sample_rate_ ||
            fallback_model_->hop_size() != hop_size_) {
            fallback_stage_.reset(new GeometryAdaptedStage(
                sample_rate_,
                hop_size_,
                fallback_model_->sample_rate(),
                fallback_model_->hop_size(),
                std::move(stage)));
        } else {
            fallback_stage_ = std::move(stage);
        }
    }

    is_using_fallback_ = true;
    telemetry_.downshift_count++;
    on_downshifted();
    return true;
}

bool MusicRemovalEngine::is_gate_available() const noexcept {
    if (!config_.require_vad_gate) return true;
    return vad_gate_ != nullptr && vad_gate_->is_loaded();
}

void MusicRemovalEngine::configure_geometry(int new_rate, int new_hop) {
    if (new_rate <= 0 || new_hop <= 0) return;
    if (new_rate == sample_rate_ && new_hop == hop_size_) return;
    sample_rate_ = new_rate;
    hop_size_ = new_hop;
    overload_.apply_timing(new_rate, new_hop, config_);
    silent_hop_.assign(static_cast<size_t>(new_hop), 0.0f);
    processed_buf_.assign(static_cast<size_t>(new_hop), 0.0f);
    crossfade_buf_.assign(static_cast<size_t>(new_hop), 0.0f);
    eos_padding_.assign(static_cast<size_t>(new_hop), 0.0f);
}

void MusicRemovalEngine::on_downshifted() noexcept {
    pending_fallback_crossfade_ = true;
    overload_.reset_streaks_after_downshift();
}

void MusicRemovalEngine::crossfade_from_constant(
    float from_val,
    const float* to,
    int size) noexcept {
    const float denom = static_cast<float>(std::max(size - 1, 1));
    for (int i = 0; i < size; ++i) {
        const float alpha = static_cast<float>(i) / denom;
        crossfade_buf_[i] = from_val * (1.0f - alpha) + to[i] * alpha;
    }
}

void MusicRemovalEngine::reset() noexcept {
    overload_.reset();
    last_processed_sample_ = 0.0f;
    emitted_mute_ = false;
    pending_fallback_crossfade_ = false;
    if (has_processed_hops_) {
        has_processed_hops_ = false;
        if (primary_stage_ != nullptr) {
            primary_stage_->reset();
        } else if (primary_model_ != nullptr) {
            primary_model_->reset();
        }
        if (fallback_stage_ != nullptr) {
            fallback_stage_->reset();
        } else if (fallback_model_ != nullptr) {
            fallback_model_->reset();
        }
        if (vad_gate_ != nullptr) vad_gate_->reset();
    }
}

}  // namespace tubik_dsp
