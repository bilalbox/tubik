#include "tubik_dsp.h"

#include <algorithm>
#include <cstring>
#include <memory>
#include <vector>

#include "audio_resampler.h"
#include "fastenhancer_model.h"
#include "music_removal_engine.h"
#include "silero_vad_gate.h"

struct tubik_dsp_handle {
    static constexpr size_t kMonoScratchCapacity = 16384;
    static constexpr size_t kOutFifoCapacity = 32768;

    std::unique_ptr<tubik_dsp::MusicRemovalEngine> engine;
    std::unique_ptr<tubik_dsp::AudioResampler> in_resampler;
    std::unique_ptr<tubik_dsp::AudioResampler> out_resampler;

    int32_t in_rate = 16000;
    int32_t in_channels = 1;
    int32_t out_rate = 16000;
    int32_t out_channels = 1;
    int32_t model_rate = 16000;
    int32_t hop_size = 512;

    bool enabled = true;
    int prev_enabled = -1;
    bool last_starts_from_silence = false;

    std::vector<float> mono_scratch;
    std::vector<float> hop_accum;
    int hop_fill = 0;

    std::vector<float> out_fifo;
    size_t fifo_read = 0;
    size_t fifo_write = 0;
    size_t fifo_size = 0;

    void push_out_frames(const float* frames, int count) noexcept {
        const size_t cap = out_fifo.size();
        for (int i = 0; i < count; ++i) {
            if (fifo_size == cap) {
                fifo_read = (fifo_read + 1) % cap;
                fifo_size--;
            }
            out_fifo[fifo_write] = frames[i];
            fifo_write = (fifo_write + 1) % cap;
            fifo_size++;
        }
    }

    int pop_out_f32(float* out_pcm, int cap_frames) noexcept {
        const size_t cap = out_fifo.size();
        const int n = static_cast<int>(std::min(fifo_size, static_cast<size_t>(cap_frames)));
        for (int i = 0; i < n; ++i) {
            const float s = std::clamp(out_fifo[fifo_read], -1.0f, 1.0f);
            fifo_read = (fifo_read + 1) % cap;
            fifo_size--;
            for (int ch = 0; ch < out_channels; ++ch) {
                out_pcm[i * out_channels + ch] = s;
            }
        }
        return n;
    }

    int pop_out_s16(int16_t* out_pcm, int cap_frames) noexcept {
        const size_t cap = out_fifo.size();
        const int n = static_cast<int>(std::min(fifo_size, static_cast<size_t>(cap_frames)));
        for (int i = 0; i < n; ++i) {
            const float s = out_fifo[fifo_read];
            fifo_read = (fifo_read + 1) % cap;
            fifo_size--;
            int16_t pcm16 = 0;
            if (s >= 1.0f) {
                pcm16 = INT16_MAX;
            } else if (s <= -1.0f) {
                pcm16 = INT16_MIN;
            } else {
                pcm16 = static_cast<int16_t>(static_cast<int32_t>(s * 32767.0f));
            }
            for (int ch = 0; ch < out_channels; ++ch) {
                out_pcm[i * out_channels + ch] = pcm16;
            }
        }
        return n;
    }

    void emit_hop_output(const tubik_dsp::HopOutput& out) noexcept {
        if (out.starts_from_silence) {
            last_starts_from_silence = true;
        }
        if ((out.is_muted || out.starts_from_silence) && out_resampler != nullptr) {
            out_resampler->reset_to_silence();
        }
        if (out_resampler == nullptr) {
            if (out.is_muted) {
                for (int i = 0; i < out.valid_samples; ++i) {
                    push_out_frames(&kZero, 1);
                }
            } else {
                push_out_frames(out.samples, out.valid_samples);
            }
        } else {
            const int n = out_resampler->resample(out.samples, out.valid_samples);
            if (out.is_muted) {
                for (int i = 0; i < n; ++i) {
                    push_out_frames(&kZero, 1);
                }
            } else {
                push_out_frames(out_resampler->output_buffer(), n);
            }
        }
    }

    void feed_mono_samples(const float* samples, int count) noexcept {
        for (int i = 0; i < count; ++i) {
            hop_accum[hop_fill++] = samples[i];
            if (hop_fill == hop_size) {
                hop_fill = 0;
                const tubik_dsp::HopOutput out = engine->process_hop(
                    hop_accum.data(), enabled, prev_enabled);
                prev_enabled = enabled ? 1 : 0;
                emit_hop_output(out);
            }
        }
    }

    static constexpr float kZero = 0.0f;
};

namespace {
void fill_status(const tubik_dsp_t* h, tubik_dsp_status_t* out_status) noexcept {
    if (h == nullptr || out_status == nullptr) return;
    out_status->sample_rate = h->model_rate;
    out_status->hop_size = h->hop_size;
    out_status->latency_samples = h->engine->latency_samples();
    out_status->is_muted_overload = h->engine->is_muted_for_overload() ? 1 : 0;
    out_status->is_using_fallback = h->engine->is_using_fallback_model() ? 1 : 0;
    out_status->starts_from_silence = h->last_starts_from_silence ? 1 : 0;
    out_status->is_enabled = h->enabled ? 1 : 0;
    out_status->is_primary_loaded = h->engine->is_primary_loaded() ? 1 : 0;
    out_status->is_vad_loaded = h->engine->is_vad_loaded() ? 1 : 0;
}
}  // namespace

extern "C" {

void tubik_dsp_config_init(tubik_dsp_config_t* config) {
    if (config == nullptr) return;
    std::memset(config, 0, sizeof(*config));
    config->struct_size = static_cast<uint32_t>(sizeof(*config));
    config->input_sample_rate = 16000;
    config->input_channels = 1;
    config->output_sample_rate = 16000;
    config->output_channels = 1;
    config->intra_op_threads = 1;
    config->enable_xnnpack = 1;
    config->enable_post_filter = 1;
    config->overload_sustain_hops = 0;
    config->downshift_sustain_hops = 0;
    config->initial_enabled = 1;
    config->initial_playback_speed = 1.0f;
}

void tubik_dsp_model_data_init(tubik_dsp_model_data_t* models) {
    if (models == nullptr) return;
    std::memset(models, 0, sizeof(*models));
    models->require_vad_gate = 1;
}

tubik_dsp_t* tubik_dsp_create_from_memory(
    const tubik_dsp_config_t* config,
    const tubik_dsp_model_data_t* models) {
    if (config == nullptr || models == nullptr) return nullptr;
    if (config->struct_size != sizeof(tubik_dsp_config_t)) return nullptr;
    if (config->input_sample_rate <= 0 || config->output_sample_rate <= 0) return nullptr;
    if (config->input_channels <= 0 || config->output_channels <= 0) return nullptr;

    const int threads = (config->intra_op_threads > 0) ? config->intra_op_threads : 1;
    const bool use_xnnpack = (config->enable_xnnpack != 0);

    std::unique_ptr<tubik_dsp::FastEnhancerModel> primary;
    if (models->primary_model_data != nullptr && models->primary_model_size > 0) {
        primary = tubik_dsp::FastEnhancerModel::create(
            models->primary_model_data,
            models->primary_model_size,
            tubik_dsp::FastEnhancerModel::kDefaultSampleRate,
            threads,
            use_xnnpack);
    }

    std::unique_ptr<tubik_dsp::FastEnhancerModel> fallback;
    if (models->fallback_model_data != nullptr && models->fallback_model_size > 0) {
        fallback = tubik_dsp::FastEnhancerModel::create(
            models->fallback_model_data,
            models->fallback_model_size,
            tubik_dsp::FastEnhancerModel::kDefaultSampleRate,
            threads,
            use_xnnpack);
    }

    std::unique_ptr<tubik_dsp::SileroVadGate> vad;
    if (models->vad_model_data != nullptr && models->vad_model_size > 0) {
        vad = tubik_dsp::SileroVadGate::create(
            models->vad_model_data,
            models->vad_model_size,
            threads,
            use_xnnpack);
    }

    tubik_dsp::EngineConfig ecfg;
    ecfg.nano_time_fn = config->clock_fn;
    ecfg.clock_user_data = config->clock_user_data;
    ecfg.overload_fn = config->overload_fn;
    ecfg.overload_user_data = config->overload_user_data;
    ecfg.overload_sustain_hops = config->overload_sustain_hops;
    ecfg.downshift_sustain_hops = config->downshift_sustain_hops;
    ecfg.enable_post_filter = (config->enable_post_filter != 0);
    ecfg.require_vad_gate = (models->require_vad_gate != 0);

    std::unique_ptr<tubik_dsp_t> handle(new tubik_dsp_t());
    handle->engine.reset(new tubik_dsp::MusicRemovalEngine(
        std::move(primary),
        std::move(fallback),
        std::move(vad),
        ecfg));
    handle->engine->set_playback_speed(config->initial_playback_speed);

    handle->in_rate = config->input_sample_rate;
    handle->in_channels = config->input_channels;
    handle->out_rate = config->output_sample_rate;
    handle->out_channels = config->output_channels;
    handle->model_rate = handle->engine->sample_rate();
    handle->hop_size = handle->engine->hop_size();
    handle->enabled = (config->initial_enabled != 0);

    if (handle->in_rate != handle->model_rate) {
        handle->in_resampler.reset(
            new tubik_dsp::AudioResampler(handle->in_rate, handle->model_rate));
    }
    if (handle->out_rate != handle->model_rate) {
        handle->out_resampler.reset(
            new tubik_dsp::AudioResampler(handle->model_rate, handle->out_rate));
    }

    handle->mono_scratch.assign(tubik_dsp_t::kMonoScratchCapacity, 0.0f);
    handle->hop_accum.assign(static_cast<size_t>(handle->hop_size), 0.0f);
    handle->out_fifo.assign(tubik_dsp_t::kOutFifoCapacity, 0.0f);

    return handle.release();
}

void tubik_dsp_reset(tubik_dsp_t* handle) {
    if (handle == nullptr) return;
    handle->engine->reset();
    if (handle->in_resampler != nullptr) handle->in_resampler->reset();
    if (handle->out_resampler != nullptr) handle->out_resampler->reset();
    handle->hop_fill = 0;
    handle->prev_enabled = -1;
    handle->last_starts_from_silence = false;
    handle->fifo_read = 0;
    handle->fifo_write = 0;
    handle->fifo_size = 0;
}

void tubik_dsp_destroy(tubik_dsp_t* handle) {
    delete handle;
}

void tubik_dsp_set_enabled(tubik_dsp_t* handle, int32_t enabled) {
    if (handle == nullptr) return;
    handle->enabled = (enabled != 0);
}

void tubik_dsp_set_playback_speed(tubik_dsp_t* handle, float speed) {
    if (handle == nullptr) return;
    handle->engine->set_playback_speed(speed);
}

float tubik_dsp_clamp_playback_speed(float speed, int32_t music_removal_enabled) {
    return tubik_dsp::MusicRemovalEngine::clamp_playback_speed(speed, music_removal_enabled != 0);
}

void tubik_dsp_get_status(const tubik_dsp_t* handle, tubik_dsp_status_t* out_status) {
    fill_status(handle, out_status);
}

void tubik_dsp_telemetry(const tubik_dsp_t* handle, tubik_dsp_telemetry_t* out_telemetry) {
    if (handle == nullptr || out_telemetry == nullptr) return;
    const auto t = handle->engine->telemetry();
    out_telemetry->total_hops_processed = t.total_hops_processed;
    out_telemetry->overload_mute_count = t.overload_mute_count;
    out_telemetry->downshift_count = t.downshift_count;
    out_telemetry->last_hop_elapsed_ms = t.last_hop_elapsed_ms;
    out_telemetry->ema_hop_elapsed_ms = t.ema_hop_elapsed_ms;
    out_telemetry->worst_hop_elapsed_ms = t.worst_hop_elapsed_ms;
    out_telemetry->realtime_multiplier = t.realtime_multiplier;
    out_telemetry->xnnpack_enabled = handle->engine->xnnpack_enabled() ? 1 : 0;
}

int32_t tubik_dsp_process_interleaved_f32(
    tubik_dsp_t* handle,
    const float* in_pcm,
    int32_t in_frames,
    float* out_pcm,
    int32_t out_capacity_frames,
    tubik_dsp_status_t* out_status) {
    if (handle == nullptr || in_frames < 0 || out_capacity_frames < 0) return -1;
    if (in_frames > 0 && in_pcm == nullptr) return -1;
    if (out_capacity_frames > 0 && out_pcm == nullptr) return -1;

    handle->last_starts_from_silence = false;

    int32_t offset = 0;
    const int32_t chunk_cap = static_cast<int32_t>(handle->mono_scratch.size());
    const float inv_ch = 1.0f / static_cast<float>(handle->in_channels);

    while (offset < in_frames) {
        const int32_t chunk = std::min(in_frames - offset, chunk_cap);
        if (handle->in_channels == 1) {
            std::memcpy(
                handle->mono_scratch.data(),
                in_pcm + offset,
                static_cast<size_t>(chunk) * sizeof(float));
        } else {
            for (int32_t i = 0; i < chunk; ++i) {
                float sum = 0.0f;
                const float* frame = in_pcm + (offset + i) * handle->in_channels;
                for (int32_t ch = 0; ch < handle->in_channels; ++ch) {
                    sum += std::clamp(frame[ch], -1.0f, 1.0f);
                }
                handle->mono_scratch[i] = sum * inv_ch;
            }
        }

        if (handle->in_resampler != nullptr) {
            const int resampled = handle->in_resampler->resample(handle->mono_scratch.data(), chunk);
            handle->feed_mono_samples(handle->in_resampler->output_buffer(), resampled);
        } else {
            handle->feed_mono_samples(handle->mono_scratch.data(), chunk);
        }
        offset += chunk;
    }

    const int32_t written = handle->pop_out_f32(out_pcm, out_capacity_frames);
    fill_status(handle, out_status);
    return written;
}

int32_t tubik_dsp_process_interleaved_s16(
    tubik_dsp_t* handle,
    const int16_t* in_pcm,
    int32_t in_frames,
    int16_t* out_pcm,
    int32_t out_capacity_frames,
    tubik_dsp_status_t* out_status) {
    if (handle == nullptr || in_frames < 0 || out_capacity_frames < 0) return -1;
    if (in_frames > 0 && in_pcm == nullptr) return -1;
    if (out_capacity_frames > 0 && out_pcm == nullptr) return -1;

    handle->last_starts_from_silence = false;

    int32_t offset = 0;
    const int32_t chunk_cap = static_cast<int32_t>(handle->mono_scratch.size());
    const float scale = (1.0f / static_cast<float>(handle->in_channels)) / 32768.0f;

    while (offset < in_frames) {
        const int32_t chunk = std::min(in_frames - offset, chunk_cap);
        for (int32_t i = 0; i < chunk; ++i) {
            int32_t sum = 0;
            const int16_t* frame = in_pcm + (offset + i) * handle->in_channels;
            for (int32_t ch = 0; ch < handle->in_channels; ++ch) {
                sum += static_cast<int32_t>(frame[ch]);
            }
            handle->mono_scratch[i] = static_cast<float>(sum) * scale;
        }

        if (handle->in_resampler != nullptr) {
            const int resampled = handle->in_resampler->resample(handle->mono_scratch.data(), chunk);
            handle->feed_mono_samples(handle->in_resampler->output_buffer(), resampled);
        } else {
            handle->feed_mono_samples(handle->mono_scratch.data(), chunk);
        }
        offset += chunk;
    }

    const int32_t written = handle->pop_out_s16(out_pcm, out_capacity_frames);
    fill_status(handle, out_status);
    return written;
}

int32_t tubik_dsp_drain(
    tubik_dsp_t* handle,
    float* out_pcm,
    int32_t out_capacity_frames,
    tubik_dsp_status_t* out_status) {
    if (handle == nullptr || out_capacity_frames < 0) return -1;
    if (out_capacity_frames > 0 && out_pcm == nullptr) return -1;

    if (handle->hop_fill > 0 || handle->prev_enabled == 1) {
        const int valid = handle->hop_fill;
        std::fill(handle->hop_accum.begin() + valid, handle->hop_accum.end(), 0.0f);
        handle->hop_fill = 0;
        handle->engine->drain_end_of_stream(
            handle->hop_accum.data(),
            valid,
            handle->enabled,
            handle->prev_enabled,
            [handle](const tubik_dsp::HopOutput& chunk) {
                handle->emit_hop_output(chunk);
                return true;
            });
        handle->prev_enabled = -1;
    }

    const int32_t written = handle->pop_out_f32(out_pcm, out_capacity_frames);
    fill_status(handle, out_status);
    return written;
}

int32_t tubik_dsp_drain_s16(
    tubik_dsp_t* handle,
    int16_t* out_pcm,
    int32_t out_capacity_frames,
    tubik_dsp_status_t* out_status) {
    if (handle == nullptr || out_capacity_frames < 0) return -1;
    if (out_capacity_frames > 0 && out_pcm == nullptr) return -1;

    if (handle->hop_fill > 0 || handle->prev_enabled == 1) {
        const int valid = handle->hop_fill;
        std::fill(handle->hop_accum.begin() + valid, handle->hop_accum.end(), 0.0f);
        handle->hop_fill = 0;
        handle->engine->drain_end_of_stream(
            handle->hop_accum.data(),
            valid,
            handle->enabled,
            handle->prev_enabled,
            [handle](const tubik_dsp::HopOutput& chunk) {
                handle->emit_hop_output(chunk);
                return true;
            });
        handle->prev_enabled = -1;
    }

    const int32_t written = handle->pop_out_s16(out_pcm, out_capacity_frames);
    fill_status(handle, out_status);
    return written;
}

}  // extern "C"
