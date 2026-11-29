#include "test_harness.h"

#include <cmath>
#include <cstring>
#include <memory>
#include <vector>

#include "fastenhancer_model.h"
#include "music_removal_engine.h"
#include "silero_vad_gate.h"
#include "tubik_dsp.h"

namespace {

using namespace tubik_dsp;
using namespace tubik_dsp::test;

struct Assets {
    std::vector<uint8_t> small;
    std::vector<uint8_t> tiny;
    std::vector<uint8_t> vad;
};

struct VirtualClockState {
    int64_t ns = 0;
    bool is_fallback = false;
    int primary_hop = 0;
    int fallback_hop = 0;
};

int64_t virtual_clock_fn(void* user_data) {
    return static_cast<VirtualClockState*>(user_data)->ns;
}

class ClockedModel final : public SpeechModel {
public:
    ClockedModel(
        std::unique_ptr<SpeechModel> inner,
        VirtualClockState* clk,
        bool is_fallback)
        : inner_(std::move(inner)), clk_(clk), is_fallback_(is_fallback) {}

    bool is_loaded() const noexcept override { return inner_->is_loaded(); }
    int sample_rate() const noexcept override { return inner_->sample_rate(); }
    int hop_size() const noexcept override { return inner_->hop_size(); }
    int latency_samples() const noexcept override { return inner_->latency_samples(); }
    bool process_hop(const float* in_hop, float* out_hop) noexcept override {
        const bool ok = inner_->process_hop(in_hop, out_hop);
        if (!is_fallback_) {
            const int idx = clk_->primary_hop++;
            clk_->ns += (idx >= 4 && idx <= 5) ? 60000000LL : 4000000LL;
        } else {
            const int idx = clk_->fallback_hop++;
            clk_->ns += (idx >= 2 && idx <= 7) ? 60000000LL : 4000000LL;
        }
        return ok;
    }
    void reset() noexcept override { inner_->reset(); }

private:
    std::unique_ptr<SpeechModel> inner_;
    VirtualClockState* clk_;
    bool is_fallback_;
};

std::unique_ptr<MusicRemovalEngine> make_engine(
    const Assets& a,
    bool use_vad,
    bool use_fallback) {
    auto primary = FastEnhancerModel::create(a.small.data(), a.small.size(), 16000, 1, true);
    std::unique_ptr<SpeechModel> fallback;
    if (use_fallback) {
        fallback = FastEnhancerModel::create(a.tiny.data(), a.tiny.size(), 16000, 1, true);
    }
    std::unique_ptr<SpeechGate> vad;
    if (use_vad) {
        vad = SileroVadGate::create(a.vad.data(), a.vad.size(), 1, true);
    }
    EngineConfig cfg;
    cfg.enable_post_filter = true;
    cfg.require_vad_gate = use_vad;
    return std::make_unique<MusicRemovalEngine>(
        std::move(primary), std::move(fallback), std::move(vad), cfg);
}

bool verify_standard_e2e(
    const std::string& name,
    const std::string& fixtures_dir,
    const Assets& a,
    bool use_vad,
    bool strict_zero_expected) {
    FixtureData fx;
    TUBIK_CHECK(read_fixture(fixtures_dir + "/" + name, fx));

    auto engine = make_engine(a, use_vad, false);
    if (use_vad) {
        TUBIK_CHECK(engine->latency_samples() == 1024);
    }

    const size_t hops = fx.hops_meta.size();
    std::vector<float> actual(fx.out_samples.size(), 0.0f);
    for (size_t h = 0; h < hops; ++h) {
        const HopOutput out = engine->process_hop(
            fx.in_samples.data() + h * fx.hop_size,
            true,
            h == 0 ? -1 : 1);
        TUBIK_CHECK(out.valid_samples == static_cast<int>(fx.hops_meta[h].valid_samples));
        TUBIK_CHECK((out.is_muted ? 1u : 0u) == fx.hops_meta[h].is_muted);
        TUBIK_CHECK((engine->is_using_fallback_model() ? 1u : 0u) == fx.hops_meta[h].is_using_fallback);
        TUBIK_CHECK((out.starts_from_silence ? 1u : 0u) == fx.hops_meta[h].starts_from_silence);
        std::memcpy(actual.data() + h * fx.hop_size, out.samples, out.valid_samples * sizeof(float));
    }

    if (strict_zero_expected) {
        TUBIK_CHECK(all_strict_zero(actual.data(), actual.size()));
    }
    const float diff = rms_diff(fx.out_samples.data(), actual.data(), actual.size());
    std::printf("[parity] %s RMS diff = %.3e\n", name.c_str(), diff);
    TUBIK_CHECK(diff < 1e-3f);
    return true;
}

bool test_toggle_midstream(const std::string& fixtures_dir, const Assets& a) {
    FixtureData fx;
    TUBIK_CHECK(read_fixture(fixtures_dir + "/e2e_toggle_midstream.bin", fx));
    auto engine = make_engine(a, false, false);

    std::vector<float> actual(fx.out_samples.size(), 0.0f);
    int prev = -1;
    for (size_t h = 0; h < fx.hops_meta.size(); ++h) {
        const bool enabled = !(h >= 10 && h <= 17);
        const HopOutput out =
            engine->process_hop(fx.in_samples.data() + h * fx.hop_size, enabled, prev);
        prev = enabled ? 1 : 0;
        TUBIK_CHECK((out.starts_from_silence ? 1u : 0u) == fx.hops_meta[h].starts_from_silence);
        if (out.starts_from_silence) {
            TUBIK_CHECK(out.samples[0] == 0.0f);
        }
        std::memcpy(actual.data() + h * fx.hop_size, out.samples, out.valid_samples * sizeof(float));
    }
    const float diff = rms_diff(fx.out_samples.data(), actual.data(), actual.size());
    std::printf("[parity] e2e_toggle_midstream.bin RMS diff = %.3e\n", diff);
    TUBIK_CHECK(diff < 1e-3f);
    return true;
}

bool test_seek_reset(const std::string& fixtures_dir, const Assets& a) {
    FixtureData fx;
    TUBIK_CHECK(read_fixture(fixtures_dir + "/e2e_seek_reset.bin", fx));
    auto engine = make_engine(a, true, false);

    std::vector<float> actual(fx.out_samples.size(), 0.0f);
    for (size_t h = 0; h < fx.hops_meta.size(); ++h) {
        if (h == 16) engine->reset();
        const int prev = (h == 0 || h == 16) ? -1 : 1;
        const HopOutput out =
            engine->process_hop(fx.in_samples.data() + h * fx.hop_size, true, prev);
        TUBIK_CHECK((out.starts_from_silence ? 1u : 0u) == fx.hops_meta[h].starts_from_silence);
        std::memcpy(actual.data() + h * fx.hop_size, out.samples, out.valid_samples * sizeof(float));
    }
    const float diff = rms_diff(fx.out_samples.data(), actual.data(), actual.size());
    std::printf("[parity] e2e_seek_reset.bin RMS diff = %.3e\n", diff);
    TUBIK_CHECK(diff < 1e-3f);
    return true;
}

bool test_overload_downshift_recovery(const std::string& fixtures_dir, const Assets& a) {
    FixtureData fx;
    TUBIK_CHECK(read_fixture(fixtures_dir + "/e2e_overload_downshift_recovery.bin", fx));

    VirtualClockState clk;
    auto primary = std::make_unique<ClockedModel>(
        FastEnhancerModel::create(a.small.data(), a.small.size(), 16000, 1, true), &clk, false);
    auto fallback = std::make_unique<ClockedModel>(
        FastEnhancerModel::create(a.tiny.data(), a.tiny.size(), 16000, 1, true), &clk, true);

    EngineConfig cfg;
    cfg.nano_time_fn = virtual_clock_fn;
    cfg.clock_user_data = &clk;
    cfg.overload_sustain_hops = 4;
    cfg.downshift_sustain_hops = 2;
    cfg.enable_post_filter = true;
    cfg.require_vad_gate = false;

    MusicRemovalEngine engine(std::move(primary), std::move(fallback), nullptr, cfg);
    std::vector<float> actual(fx.out_samples.size(), 0.0f);

    for (size_t h = 0; h < fx.hops_meta.size(); ++h) {
        const HopOutput out =
            engine.process_hop(fx.in_samples.data() + h * fx.hop_size, true, h == 0 ? -1 : 1);
        TUBIK_CHECK((out.is_muted ? 1u : 0u) == fx.hops_meta[h].is_muted);
        TUBIK_CHECK((engine.is_using_fallback_model() ? 1u : 0u) == fx.hops_meta[h].is_using_fallback);
        TUBIK_CHECK((out.starts_from_silence ? 1u : 0u) == fx.hops_meta[h].starts_from_silence);
        if (out.is_muted) {
            TUBIK_CHECK(all_strict_zero(out.samples, out.valid_samples));
        }
        std::memcpy(actual.data() + h * fx.hop_size, out.samples, out.valid_samples * sizeof(float));
    }

    const float diff = rms_diff(fx.out_samples.data(), actual.data(), actual.size());
    std::printf("[parity] e2e_overload_downshift_recovery.bin RMS diff = %.3e\n", diff);
    TUBIK_CHECK(diff < 1e-3f);
    return true;
}

bool test_eos_drain(const std::string& fixtures_dir, const Assets& a) {
    FixtureData fx;
    TUBIK_CHECK(read_fixture(fixtures_dir + "/e2e_eos_drain.bin", fx));
    auto engine = make_engine(a, true, false);

    std::vector<float> actual;
    std::vector<HopMeta> metas;
    const size_t full_hops = 12;
    for (size_t h = 0; h < full_hops; ++h) {
        const HopOutput out =
            engine->process_hop(fx.in_samples.data() + h * fx.hop_size, true, h == 0 ? -1 : 1);
        actual.insert(actual.end(), out.samples, out.samples + out.valid_samples);
        metas.push_back(HopMeta{
            static_cast<uint32_t>(out.valid_samples),
            out.is_muted ? 1u : 0u,
            engine->is_using_fallback_model() ? 1u : 0u,
            out.starts_from_silence ? 1u : 0u,
        });
    }
    engine->drain_end_of_stream(
        fx.in_samples.data() + full_hops * fx.hop_size,
        137,
        true,
        1,
        [&](const HopOutput& chunk) {
            actual.insert(actual.end(), chunk.samples, chunk.samples + chunk.valid_samples);
            metas.push_back(HopMeta{
                static_cast<uint32_t>(chunk.valid_samples),
                chunk.is_muted ? 1u : 0u,
                engine->is_using_fallback_model() ? 1u : 0u,
                chunk.starts_from_silence ? 1u : 0u,
            });
            return true;
        });

    TUBIK_CHECK(actual.size() == fx.out_samples.size());
    TUBIK_CHECK(metas.size() == fx.hops_meta.size());
    for (size_t i = 0; i < metas.size(); ++i) {
        TUBIK_CHECK(metas[i].valid_samples == fx.hops_meta[i].valid_samples);
        TUBIK_CHECK(metas[i].is_muted == fx.hops_meta[i].is_muted);
    }
    const float diff = rms_diff(fx.out_samples.data(), actual.data(), actual.size());
    std::printf("[parity] e2e_eos_drain.bin RMS diff = %.3e\n", diff);
    TUBIK_CHECK(diff < 1e-3f);
    return true;
}

bool test_c_abi_fail_closed_and_streaming(const Assets& a) {
    // 1. Corrupt primary & missing VAD -> must fail closed (strict 0.0f)
    {
        tubik_dsp_config_t cfg;
        tubik_dsp_model_data_t models;
        tubik_dsp_config_init(&cfg);
        tubik_dsp_model_data_init(&models);
        const uint8_t garbage[16] = {1, 2, 3, 4};
        models.primary_model_data = garbage;
        models.primary_model_size = sizeof(garbage);
        models.require_vad_gate = 1;

        tubik_dsp_t* dsp = tubik_dsp_create_from_memory(&cfg, &models);
        TUBIK_CHECK(dsp != nullptr);

        std::vector<float> in_pcm(1024, 0.4f);
        std::vector<float> out_pcm(1024, 99.0f);
        tubik_dsp_status_t st{};
        const int32_t n =
            tubik_dsp_process_interleaved_f32(dsp, in_pcm.data(), 1024, out_pcm.data(), 1024, &st);
        TUBIK_CHECK(n == 1024);
        TUBIK_CHECK(st.is_muted_overload == 1);
        TUBIK_CHECK(st.is_primary_loaded == 0);
        TUBIK_CHECK(all_strict_zero(out_pcm.data(), static_cast<size_t>(n)));
        tubik_dsp_destroy(dsp);
    }

    // 2. Corrupt primary + valid fallback + valid VAD -> downshifts to fallback cleanly
    {
        tubik_dsp_config_t cfg;
        tubik_dsp_model_data_t models;
        tubik_dsp_config_init(&cfg);
        tubik_dsp_model_data_init(&models);
        const uint8_t garbage[16] = {9, 8, 7};
        models.primary_model_data = garbage;
        models.primary_model_size = sizeof(garbage);
        models.fallback_model_data = a.tiny.data();
        models.fallback_model_size = a.tiny.size();
        models.vad_model_data = a.vad.data();
        models.vad_model_size = a.vad.size();
        models.require_vad_gate = 1;

        tubik_dsp_t* dsp = tubik_dsp_create_from_memory(&cfg, &models);
        TUBIK_CHECK(dsp != nullptr);
        tubik_dsp_status_t st{};
        tubik_dsp_get_status(dsp, &st);
        TUBIK_CHECK(st.is_using_fallback == 1);
        TUBIK_CHECK(st.is_vad_loaded == 1);
        tubik_dsp_destroy(dsp);
    }

    // 3. Stereo 48 kHz s16 streaming + drain + telemetry + speed clamp
    {
        TUBIK_CHECK(tubik_dsp_clamp_playback_speed(2.0f, 1) == 1.5f);
        TUBIK_CHECK(tubik_dsp_clamp_playback_speed(2.0f, 0) == 2.0f);

        tubik_dsp_config_t cfg;
        tubik_dsp_model_data_t models;
        tubik_dsp_config_init(&cfg);
        tubik_dsp_model_data_init(&models);
        cfg.input_sample_rate = 48000;
        cfg.input_channels = 2;
        cfg.output_sample_rate = 48000;
        cfg.output_channels = 2;
        models.primary_model_data = a.small.data();
        models.primary_model_size = a.small.size();
        models.fallback_model_data = a.tiny.data();
        models.fallback_model_size = a.tiny.size();
        models.vad_model_data = a.vad.data();
        models.vad_model_size = a.vad.size();

        tubik_dsp_t* dsp = tubik_dsp_create_from_memory(&cfg, &models);
        TUBIK_CHECK(dsp != nullptr);

        std::vector<int16_t> in_s16(4800 * 2, 0);
        std::vector<int16_t> out_s16(16384 * 2, 0);
        tubik_dsp_status_t st{};
        const int32_t w1 =
            tubik_dsp_process_interleaved_s16(dsp, in_s16.data(), 4800, out_s16.data(), 16384, &st);
        TUBIK_CHECK(w1 >= 0);
        const int32_t w2 = tubik_dsp_drain_s16(dsp, out_s16.data(), 16384, &st);
        TUBIK_CHECK(w2 >= 0);

        tubik_dsp_telemetry_t tel{};
        tubik_dsp_telemetry(dsp, &tel);
        TUBIK_CHECK(tel.total_hops_processed > 0);
        tubik_dsp_destroy(dsp);
    }

    return true;
}

}  // namespace

bool run_parity_and_policy_tests(const std::string& fixtures_dir, const std::string& assets_dir) {
    Assets a;
    TUBIK_CHECK(read_file_bytes(assets_dir + "/fastenhancer_s_16k.onnx", a.small));
    TUBIK_CHECK(read_file_bytes(assets_dir + "/fastenhancer_t_16k.onnx", a.tiny));
    TUBIK_CHECK(read_file_bytes(assets_dir + "/silero_vad.onnx", a.vad));

    TUBIK_CHECK(verify_standard_e2e("e2e_model_postfilter_no_vad.bin", fixtures_dir, a, false, false));
    TUBIK_CHECK(verify_standard_e2e("e2e_speech_music_with_vad.bin", fixtures_dir, a, true, false));
    TUBIK_CHECK(verify_standard_e2e("e2e_pure_silence.bin", fixtures_dir, a, true, true));
    TUBIK_CHECK(verify_standard_e2e("e2e_pure_music.bin", fixtures_dir, a, true, false));
    TUBIK_CHECK(test_toggle_midstream(fixtures_dir, a));
    TUBIK_CHECK(test_seek_reset(fixtures_dir, a));
    TUBIK_CHECK(test_overload_downshift_recovery(fixtures_dir, a));
    TUBIK_CHECK(test_eos_drain(fixtures_dir, a));
    TUBIK_CHECK(test_c_abi_fail_closed_and_streaming(a));
    return true;
}
