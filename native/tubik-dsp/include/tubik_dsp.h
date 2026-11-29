#ifndef TUBIK_DSP_H
#define TUBIK_DSP_H

#include <stddef.h>
#include <stdint.h>

#if defined(_WIN32) || defined(__CYGWIN__)
#if defined(TUBIK_DSP_SHARED)
#if defined(TUBIK_DSP_EXPORTS)
#define TUBIK_DSP_API __declspec(dllexport)
#else
#define TUBIK_DSP_API __declspec(dllimport)
#endif
#else
#define TUBIK_DSP_API
#endif
#elif defined(__GNUC__) || defined(__clang__)
#define TUBIK_DSP_API __attribute__((visibility("default")))
#else
#define TUBIK_DSP_API
#endif

#define TUBIK_DSP_ABI_VERSION 1u

#ifdef __cplusplus
extern "C" {
#endif

typedef struct tubik_dsp_handle tubik_dsp_t;

typedef int64_t (*tubik_dsp_clock_fn)(void* user_data);
typedef void (*tubik_dsp_overload_fn)(double measured_rate, void* user_data);

typedef struct tubik_dsp_config {
    uint32_t struct_size;
    int32_t input_sample_rate;
    int32_t input_channels;
    int32_t output_sample_rate;
    int32_t output_channels;
    int32_t intra_op_threads;
    int32_t enable_xnnpack;
    int32_t enable_post_filter;
    int32_t overload_sustain_hops;
    int32_t downshift_sustain_hops;
    int32_t initial_enabled;
    float initial_playback_speed;
    tubik_dsp_clock_fn clock_fn;
    void* clock_user_data;
    tubik_dsp_overload_fn overload_fn;
    void* overload_user_data;
} tubik_dsp_config_t;

typedef struct tubik_dsp_model_data {
    const void* primary_model_data;
    size_t primary_model_size;
    const void* fallback_model_data;
    size_t fallback_model_size;
    const void* vad_model_data;
    size_t vad_model_size;
    int32_t require_vad_gate;
} tubik_dsp_model_data_t;

typedef struct tubik_dsp_status {
    int32_t sample_rate;
    int32_t hop_size;
    int32_t latency_samples;
    int32_t is_muted_overload;
    int32_t is_using_fallback;
    int32_t starts_from_silence;
    int32_t is_enabled;
    int32_t is_primary_loaded;
    int32_t is_vad_loaded;
} tubik_dsp_status_t;

typedef struct tubik_dsp_telemetry {
    uint64_t total_hops_processed;
    uint64_t overload_mute_count;
    uint64_t downshift_count;
    double last_hop_elapsed_ms;
    double ema_hop_elapsed_ms;
    double worst_hop_elapsed_ms;
    double realtime_multiplier;
    int32_t xnnpack_enabled;
} tubik_dsp_telemetry_t;

TUBIK_DSP_API void tubik_dsp_config_init(tubik_dsp_config_t* config);
TUBIK_DSP_API void tubik_dsp_model_data_init(tubik_dsp_model_data_t* models);

TUBIK_DSP_API tubik_dsp_t* tubik_dsp_create_from_memory(
    const tubik_dsp_config_t* config,
    const tubik_dsp_model_data_t* models);

TUBIK_DSP_API void tubik_dsp_reset(tubik_dsp_t* handle);
TUBIK_DSP_API void tubik_dsp_destroy(tubik_dsp_t* handle);

TUBIK_DSP_API void tubik_dsp_set_enabled(tubik_dsp_t* handle, int32_t enabled);
TUBIK_DSP_API void tubik_dsp_set_playback_speed(tubik_dsp_t* handle, float speed);
TUBIK_DSP_API float tubik_dsp_clamp_playback_speed(float speed, int32_t music_removal_enabled);

TUBIK_DSP_API void tubik_dsp_get_status(const tubik_dsp_t* handle, tubik_dsp_status_t* out_status);
TUBIK_DSP_API void tubik_dsp_telemetry(const tubik_dsp_t* handle, tubik_dsp_telemetry_t* out_telemetry);

TUBIK_DSP_API int32_t tubik_dsp_process_interleaved_f32(
    tubik_dsp_t* handle,
    const float* in_pcm,
    int32_t in_frames,
    float* out_pcm,
    int32_t out_capacity_frames,
    tubik_dsp_status_t* out_status);

TUBIK_DSP_API int32_t tubik_dsp_process_interleaved_s16(
    tubik_dsp_t* handle,
    const int16_t* in_pcm,
    int32_t in_frames,
    int16_t* out_pcm,
    int32_t out_capacity_frames,
    tubik_dsp_status_t* out_status);

TUBIK_DSP_API int32_t tubik_dsp_drain(
    tubik_dsp_t* handle,
    float* out_pcm,
    int32_t out_capacity_frames,
    tubik_dsp_status_t* out_status);

TUBIK_DSP_API int32_t tubik_dsp_drain_s16(
    tubik_dsp_t* handle,
    int16_t* out_pcm,
    int32_t out_capacity_frames,
    tubik_dsp_status_t* out_status);

#ifdef __cplusplus
}
#endif

#endif /* TUBIK_DSP_H */
