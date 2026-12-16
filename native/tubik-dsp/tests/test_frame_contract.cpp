// Plan 048 step 3: the frame-count contract of the C ABI with the real models.
//
// For one continuous stream, process + drain emit, at the 16 kHz model rate:
//   M + latency_samples
// where M is what the input resampler produced from the N accepted input frames
// (floor(N * 16000 / in_rate), within resampler rounding) and latency_samples (model-rate samples:
// model delay + post-filter delay + gate lookahead) is the padding the drain adds while enabled.
// Process alone emits whole hops only; the drain emits the partial hop plus the padding.
#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>

#include "test_harness.h"
#include "tubik_dsp.h"

namespace {

using tubik_dsp::test::read_file_bytes;

struct Models {
    std::vector<uint8_t> small;
    std::vector<uint8_t> tiny;
    std::vector<uint8_t> vad;
};

struct Totals {
    int64_t processed = 0;
    int64_t drained = 0;
    int32_t latency = 0;
    int32_t hop = 0;
};

tubik_dsp_t* create(const Models& m, int32_t in_rate, int32_t in_channels) {
    tubik_dsp_config_t cfg;
    tubik_dsp_model_data_t models;
    tubik_dsp_config_init(&cfg);
    tubik_dsp_model_data_init(&models);
    cfg.input_sample_rate = in_rate;
    cfg.input_channels = in_channels;
    cfg.output_sample_rate = 16000;
    cfg.output_channels = 1;
    models.primary_model_data = m.small.data();
    models.primary_model_size = m.small.size();
    models.fallback_model_data = m.tiny.data();
    models.fallback_model_size = m.tiny.size();
    models.vad_model_data = m.vad.data();
    models.vad_model_size = m.vad.size();
    return tubik_dsp_create_from_memory(&cfg, &models);
}

// Deterministic uneven chunk sizes (an LCG), so boundaries never line up with hops.
std::vector<int32_t> chunks_for(int64_t total, uint32_t seed) {
    std::vector<int32_t> out;
    uint32_t state = seed;
    int64_t left = total;
    while (left > 0) {
        state = state * 1664525u + 1013904223u;
        const int32_t size = static_cast<int32_t>(1 + (state >> 8) % 4801u);
        const int32_t n = static_cast<int32_t>(left < size ? left : size);
        out.push_back(n);
        left -= n;
    }
    return out;
}

bool run_stream(
    const Models& m,
    int32_t in_rate,
    int32_t channels,
    bool float_pcm,
    int64_t total_frames,
    uint32_t seed,
    Totals& t) {
    tubik_dsp_t* dsp = create(m, in_rate, channels);
    TUBIK_CHECK(dsp != nullptr);
    tubik_dsp_status_t st{};
    tubik_dsp_get_status(dsp, &st);
    t.latency = st.latency_samples;
    t.hop = st.hop_size;

    constexpr int32_t kOutCap = 32768;
    std::vector<float> in_f;
    std::vector<int16_t> in_s;
    std::vector<float> out_f(kOutCap);
    std::vector<int16_t> out_s(kOutCap);
    int64_t frame = 0;
    for (int32_t n : chunks_for(total_frames, seed)) {
        int32_t written = 0;
        if (float_pcm) {
            in_f.assign(static_cast<size_t>(n) * channels, 0.0f);
            for (int32_t i = 0; i < n * channels; ++i) {
                in_f[i] = 0.2f * static_cast<float>(((frame + i / channels) % 97) - 48) / 48.0f;
            }
            written = tubik_dsp_process_interleaved_f32(dsp, in_f.data(), n, out_f.data(), kOutCap, &st);
        } else {
            in_s.assign(static_cast<size_t>(n) * channels, 0);
            for (int32_t i = 0; i < n * channels; ++i) {
                in_s[i] = static_cast<int16_t>((((frame + i / channels) % 97) - 48) * 100);
            }
            written = tubik_dsp_process_interleaved_s16(dsp, in_s.data(), n, out_s.data(), kOutCap, &st);
        }
        TUBIK_CHECK(written >= 0);
        TUBIK_CHECK(written % t.hop == 0);  // process emits whole hops only
        t.processed += written;
        frame += n;
    }
    int32_t drained = 0;
    do {
        drained = float_pcm ? tubik_dsp_drain(dsp, out_f.data(), 4096, &st)
                            : tubik_dsp_drain_s16(dsp, out_s.data(), 4096, &st);
        TUBIK_CHECK(drained >= 0);
        t.drained += drained;
    } while (drained > 0);
    tubik_dsp_destroy(dsp);
    return true;
}

bool check_case(const Models& m, int32_t in_rate, int32_t channels, bool float_pcm, int64_t frames) {
    Totals a;
    Totals b;
    TUBIK_CHECK(run_stream(m, in_rate, channels, float_pcm, frames, 48u, a));
    TUBIK_CHECK(run_stream(m, in_rate, channels, float_pcm, frames, 4801u, b));
    const int64_t model_frames = frames * 16000 / in_rate;
    const int64_t total = a.processed + a.drained;
    const int64_t error = total - (model_frames + a.latency);
    std::printf(
        "  frame contract %5d Hz x%d %s %7lld frames: processed %lld + drained %lld (latency %d) "
        "= %lld, expected %lld, error %lld\n",
        in_rate, channels, float_pcm ? "f32" : "s16", static_cast<long long>(frames),
        static_cast<long long>(a.processed), static_cast<long long>(a.drained), a.latency,
        static_cast<long long>(total), static_cast<long long>(model_frames + a.latency),
        static_cast<long long>(error));
    // At most one frame of rational rounding in the resampler for one continuous segment.
    TUBIK_CHECK(error >= -1 && error <= 1);
    if (in_rate == 16000) TUBIK_CHECK(error == 0);
    // Chunk boundaries never change the total.
    TUBIK_CHECK(a.processed + a.drained == b.processed + b.drained);
    // Process emitted every whole hop; the drain only the partial hop plus the padding.
    TUBIK_CHECK(a.drained <= a.hop + a.latency + 1);
    return true;
}

}  // namespace

bool run_frame_contract_tests(const std::string& assets_dir) {
    Models m;
    TUBIK_CHECK(read_file_bytes(assets_dir + "/fastenhancer_s_16k.onnx", m.small));
    TUBIK_CHECK(read_file_bytes(assets_dir + "/fastenhancer_t_16k.onnx", m.tiny));
    TUBIK_CHECK(read_file_bytes(assets_dir + "/silero_vad.onnx", m.vad));

    for (int64_t frames : {100LL, 600LL, 110250LL}) {  // short clips and 2.3 s
        TUBIK_CHECK(check_case(m, 48000, 2, false, frames * 3));
        TUBIK_CHECK(check_case(m, 44100, 2, true, frames * 441 / 160));
        TUBIK_CHECK(check_case(m, 16000, 1, false, frames));
        TUBIK_CHECK(check_case(m, 16000, 1, true, frames));
    }
    return true;
}
