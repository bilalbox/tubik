#include "test_harness.h"

#include <cmath>
#include <memory>
#include <vector>

#include "audio_resampler.h"
#include "music_removal_engine.h"
#include "speech_post_filter.h"

namespace {

using namespace tubik_dsp;
using namespace tubik_dsp::test;

class ConstantFakeModel final : public SpeechModel {
public:
    ConstantFakeModel(int sr, int hop, float val) : sr_(sr), hop_(hop), val_(val) {}
    bool is_loaded() const noexcept override { return true; }
    int sample_rate() const noexcept override { return sr_; }
    int hop_size() const noexcept override { return hop_; }
    int latency_samples() const noexcept override { return hop_; }
    bool process_hop(const float*, float* out_hop) noexcept override {
        for (int i = 0; i < hop_; ++i) out_hop[i] = val_;
        return true;
    }
    void reset() noexcept override {}

private:
    int sr_;
    int hop_;
    float val_;
};

bool test_resampler_48k_to_16k(const std::string& fixtures_dir) {
    FixtureData fx;
    TUBIK_CHECK(read_fixture(fixtures_dir + "/resampler_48k_to_16k.bin", fx));

    AudioResampler resampler(48000, 16000);
    std::vector<float> actual;
    const size_t hops = fx.hops_meta.size();
    for (size_t h = 0; h < hops; ++h) {
        const int n = resampler.resample(fx.in_samples.data() + h * fx.hop_size, fx.hop_size);
        TUBIK_CHECK(n == static_cast<int>(fx.hops_meta[h].valid_samples));
        actual.insert(actual.end(), resampler.output_buffer(), resampler.output_buffer() + n);
    }
    TUBIK_CHECK(actual.size() == fx.out_samples.size());
    const float diff = rms_diff(fx.out_samples.data(), actual.data(), actual.size());
    std::printf("[component] resampler_48k_to_16k RMS diff = %.3e\n", diff);
    TUBIK_CHECK(diff < 1e-5f);
    return true;
}

bool test_resampler_16k_to_48k(const std::string& fixtures_dir) {
    FixtureData fx;
    TUBIK_CHECK(read_fixture(fixtures_dir + "/resampler_16k_to_48k.bin", fx));

    AudioResampler resampler(16000, 48000);
    std::vector<float> actual;
    const size_t hops = fx.hops_meta.size();
    for (size_t h = 0; h < hops; ++h) {
        if (fx.hops_meta[h].starts_from_silence != 0) {
            resampler.reset_to_silence();
        }
        const int n = resampler.resample(fx.in_samples.data() + h * fx.hop_size, fx.hop_size);
        TUBIK_CHECK(n == static_cast<int>(fx.hops_meta[h].valid_samples));
        actual.insert(actual.end(), resampler.output_buffer(), resampler.output_buffer() + n);
    }
    TUBIK_CHECK(actual.size() == fx.out_samples.size());
    const float diff = rms_diff(fx.out_samples.data(), actual.data(), actual.size());
    std::printf("[component] resampler_16k_to_48k RMS diff = %.3e\n", diff);
    TUBIK_CHECK(diff < 1e-5f);
    return true;
}

bool test_resampler_aliasing_rejection() {
    auto measure_rms = [](double freq_hz) {
        AudioResampler resampler(48000, 16000);
        double sum_sq = 0.0;
        int total = 0;
        std::vector<float> hop(512);
        for (int h = 0; h < 8; ++h) {
            for (int i = 0; i < 512; ++i) {
                const double t = static_cast<double>(h * 512 + i) / 48000.0;
                hop[i] = static_cast<float>(0.4 * std::sin(2.0 * 3.14159265358979323846 * freq_hz * t));
            }
            const int cnt = resampler.resample(hop.data(), 512);
            if (h >= 3) {
                for (int i = 0; i < cnt; ++i) {
                    const double s = resampler.output_buffer()[i];
                    sum_sq += s * s;
                }
                total += cnt;
            }
        }
        return static_cast<float>(std::sqrt(sum_sq / total));
    };

    TUBIK_CHECK(measure_rms(1000.0) > 0.25f);
    TUBIK_CHECK(measure_rms(12000.0) < 0.01f);
    TUBIK_CHECK(measure_rms(14000.0) < 0.003f);
    return true;
}

bool test_post_filter_parity(const std::string& fixtures_dir) {
    FixtureData fx;
    TUBIK_CHECK(read_fixture(fixtures_dir + "/postfilter_16k.bin", fx));

    SpeechPostFilter pf(16000, 256);
    const size_t hops = fx.hops_meta.size();
    const size_t half_in = fx.in_samples.size() / 2;
    std::vector<float> actual(fx.out_samples.size(), 0.0f);

    for (size_t h = 0; h < hops; ++h) {
        const float* raw = fx.in_samples.data() + h * fx.hop_size;
        const float* enh = fx.in_samples.data() + half_in + h * fx.hop_size;
        const float* pre = pf.pre_filter_input(raw);
        if (fx.hops_meta[h].is_muted != 0) {
            pf.advance_delay_only(pre, enh);
        } else {
            const float* out = pf.apply_spectral_filter(pre, enh);
            std::memcpy(actual.data() + h * fx.hop_size, out, fx.hop_size * sizeof(float));
        }
    }

    const float diff = rms_diff(fx.out_samples.data(), actual.data(), actual.size());
    std::printf("[component] postfilter_16k RMS diff = %.3e\n", diff);
    TUBIK_CHECK(diff < 1e-4f);
    return true;
}

class FailingPrimaryModel final : public SpeechModel {
public:
    FailingPrimaryModel(int sr, int hop) : sr_(sr), hop_(hop) {}
    bool is_loaded() const noexcept override { return true; }
    int sample_rate() const noexcept override { return sr_; }
    int hop_size() const noexcept override { return hop_; }
    int latency_samples() const noexcept override { return hop_; }
    bool process_hop(const float*, float*) noexcept override { return false; }
    void reset() noexcept override {}

private:
    int sr_;
    int hop_;
};

bool test_geometry_adapted_fallback() {
    auto failing_primary = std::make_unique<FailingPrimaryModel>(48000, 512);
    auto fallback_16k = std::make_unique<ConstantFakeModel>(16000, 160, 0.5f);
    EngineConfig cfg;
    cfg.enable_post_filter = false;
    cfg.require_vad_gate = false;
    MusicRemovalEngine engine(std::move(failing_primary), std::move(fallback_16k), nullptr, cfg);

    TUBIK_CHECK(engine.sample_rate() == 48000);
    TUBIK_CHECK(engine.hop_size() == 512);
    std::vector<float> hop(static_cast<size_t>(engine.hop_size()), 0.5f);
    bool saw_signal = false;
    for (int i = 0; i < 6; ++i) {
        const HopOutput out = engine.process_hop(hop.data(), true, i == 0 ? -1 : 1);
        TUBIK_CHECK(!out.is_muted);
        TUBIK_CHECK(out.valid_samples == engine.hop_size());
        for (int j = 0; j < out.valid_samples; ++j) {
            if (out.samples[j] > 0.2f) saw_signal = true;
        }
    }
    TUBIK_CHECK(engine.is_using_fallback_model());
    TUBIK_CHECK(saw_signal);
    return true;
}

}  // namespace

bool run_component_tests(const std::string& fixtures_dir) {
    TUBIK_CHECK(test_resampler_48k_to_16k(fixtures_dir));
    TUBIK_CHECK(test_resampler_16k_to_48k(fixtures_dir));
    TUBIK_CHECK(test_resampler_aliasing_rejection());
    TUBIK_CHECK(test_post_filter_parity(fixtures_dir));
    TUBIK_CHECK(test_geometry_adapted_fallback());
    return true;
}
