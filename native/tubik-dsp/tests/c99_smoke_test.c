#include "tubik_dsp.h"

static int64_t dummy_clock(void* user_data) {
    (void)user_data;
    return 0;
}

static void dummy_overload(double measured_rate, void* user_data) {
    (void)measured_rate;
    (void)user_data;
}

int main(void) {
    tubik_dsp_config_t cfg;
    tubik_dsp_model_data_t models;
    tubik_dsp_status_t status;
    tubik_dsp_telemetry_t telemetry;
    uint32_t abi = TUBIK_DSP_ABI_VERSION;

    void (*fn_cfg)(tubik_dsp_config_t*) = tubik_dsp_config_init;
    void (*fn_models)(tubik_dsp_model_data_t*) = tubik_dsp_model_data_init;
    tubik_dsp_t* (*fn_create)(const tubik_dsp_config_t*, const tubik_dsp_model_data_t*) =
        tubik_dsp_create_from_memory;
    void (*fn_reset)(tubik_dsp_t*) = tubik_dsp_reset;
    void (*fn_destroy)(tubik_dsp_t*) = tubik_dsp_destroy;
    void (*fn_set_enabled)(tubik_dsp_t*, int32_t) = tubik_dsp_set_enabled;
    void (*fn_set_speed)(tubik_dsp_t*, float) = tubik_dsp_set_playback_speed;
    float (*fn_clamp_speed)(float, int32_t) = tubik_dsp_clamp_playback_speed;
    void (*fn_get_status)(const tubik_dsp_t*, tubik_dsp_status_t*) = tubik_dsp_get_status;
    void (*fn_telemetry)(const tubik_dsp_t*, tubik_dsp_telemetry_t*) = tubik_dsp_telemetry;
    int32_t (*fn_proc_f32)(tubik_dsp_t*, const float*, int32_t, float*, int32_t, tubik_dsp_status_t*) =
        tubik_dsp_process_interleaved_f32;
    int32_t (*fn_proc_s16)(tubik_dsp_t*, const int16_t*, int32_t, int16_t*, int32_t, tubik_dsp_status_t*) =
        tubik_dsp_process_interleaved_s16;
    int32_t (*fn_drain)(tubik_dsp_t*, float*, int32_t, tubik_dsp_status_t*) = tubik_dsp_drain;
    int32_t (*fn_drain_s16)(tubik_dsp_t*, int16_t*, int32_t, tubik_dsp_status_t*) =
        tubik_dsp_drain_s16;

    cfg.struct_size = (uint32_t)sizeof(cfg);
    cfg.clock_fn = dummy_clock;
    cfg.overload_fn = dummy_overload;
    models.require_vad_gate = 1;
    status.latency_samples = 0;
    telemetry.xnnpack_enabled = 0;

    (void)abi;
    (void)cfg;
    (void)models;
    (void)fn_cfg;
    (void)fn_models;
    (void)fn_create;
    (void)fn_reset;
    (void)fn_destroy;
    (void)fn_set_enabled;
    (void)fn_set_speed;
    (void)fn_clamp_speed;
    (void)fn_get_status;
    (void)fn_telemetry;
    (void)fn_proc_f32;
    (void)fn_proc_s16;
    (void)fn_drain;
    (void)fn_drain_s16;
    (void)status;
    (void)telemetry;
    return 0;
}
