#include <atomic>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dlfcn.h>
#include <memory>
#include <new>
#include <vector>

#include "audio_resampler.h"
#include "music_removal_engine.h"
#include "speech_post_filter.h"
#include "test_harness.h"
#include "tubik_dsp.h"

namespace {
std::atomic<bool> g_track_allocs{false};
std::atomic<uint64_t> g_total_allocs{0};
std::atomic<uint64_t> g_non_ort_allocs{0};
}  // namespace

#if defined(__GNUC__) || defined(__clang__)
#define TUBIK_NOINLINE __attribute__((noinline))
#else
#define TUBIK_NOINLINE
#endif

static void record_alloc(void* caller) noexcept {
    g_total_allocs.fetch_add(1, std::memory_order_relaxed);
    Dl_info info{};
    if (dladdr(caller, &info) != 0 && info.dli_fname != nullptr &&
        std::strstr(info.dli_fname, "libonnxruntime") != nullptr) {
        return;
    }
    g_non_ort_allocs.fetch_add(1, std::memory_order_relaxed);
}

TUBIK_NOINLINE void* operator new(std::size_t sz) {
    if (g_track_allocs.load(std::memory_order_relaxed)) {
        record_alloc(__builtin_return_address(0));
    }
    if (sz == 0) sz = 1;
    void* p = std::malloc(sz);
    if (p == nullptr) std::abort();
    return p;
}

TUBIK_NOINLINE void* operator new[](std::size_t sz) {
    if (g_track_allocs.load(std::memory_order_relaxed)) {
        record_alloc(__builtin_return_address(0));
    }
    if (sz == 0) sz = 1;
    void* p = std::malloc(sz);
    if (p == nullptr) std::abort();
    return p;
}

TUBIK_NOINLINE void operator delete(void* p) noexcept {
    std::free(p);
}

TUBIK_NOINLINE void operator delete(void* p, std::size_t) noexcept {
    std::free(p);
}

TUBIK_NOINLINE void operator delete[](void* p) noexcept {
    std::free(p);
}

TUBIK_NOINLINE void operator delete[](void* p, std::size_t) noexcept {
    std::free(p);
}

namespace {

using namespace tubik_dsp;
using namespace tubik_dsp::test;

struct AllocGuard {
    AllocGuard() {
        g_total_allocs.store(0, std::memory_order_seq_cst);
        g_non_ort_allocs.store(0, std::memory_order_seq_cst);
        g_track_allocs.store(true, std::memory_order_seq_cst);
    }
    ~AllocGuard() {
        g_track_allocs.store(false, std::memory_order_seq_cst);
    }
    uint64_t total() const { return g_total_allocs.load(std::memory_order_seq_cst); }
    uint64_t non_ort() const { return g_non_ort_allocs.load(std::memory_order_seq_cst); }
};

class InstantModel final : public SpeechModel {
public:
    bool is_loaded() const noexcept override { return true; }
    int sample_rate() const noexcept override { return 16000; }
    int hop_size() const noexcept override { return 512; }
    int latency_samples() const noexcept override { return 256; }
    bool process_hop(const float* in_hop, float* out_hop) noexcept override {
        std::memcpy(out_hop, in_hop, 512 * sizeof(float));
        return true;
    }
    void reset() noexcept override {}
};

class InstantGate final : public SpeechGate {
public:
    bool is_loaded() const noexcept override { return true; }
    int prepare(int, int) noexcept override { return 1; }
    GainPair process_hop(const float*, int, int, float) noexcept override {
        return GainPair{1.0f, 1.0f};
    }
    void reset() noexcept override {}
};

}  // namespace

int main(int argc, char** argv) {
    if (argc < 2) {
        std::fprintf(stderr, "Usage: %s <assets_dir>\n", argv[0]);
        return 2;
    }
    const std::string assets_dir = argv[1];

    // 1. Pure DSP components + MusicRemovalEngine + C ABI fail-closed/disabled (strict unfiltered 0)
    {
        AudioResampler resampler_down(48000, 16000);
        AudioResampler resampler_up(16000, 48000);
        SpeechPostFilter pf(16000, 256);
        EngineConfig cfg;
        cfg.enable_post_filter = true;
        cfg.require_vad_gate = true;
        MusicRemovalEngine engine(
            std::make_unique<InstantModel>(),
            nullptr,
            std::make_unique<InstantGate>(),
            cfg);

        tubik_dsp_config_t c_cfg;
        tubik_dsp_model_data_t c_models;
        tubik_dsp_config_init(&c_cfg);
        tubik_dsp_model_data_init(&c_models);
        c_cfg.input_sample_rate = 48000;
        c_cfg.input_channels = 2;
        c_cfg.output_sample_rate = 48000;
        c_cfg.output_channels = 2;
        tubik_dsp_t* c_dsp = tubik_dsp_create_from_memory(&c_cfg, &c_models);
        if (c_dsp == nullptr) return 1;

        std::vector<float> hop(512, 0.25f);
        std::vector<float> in_f32(1536 * 2, 0.1f);
        std::vector<float> out_f32(4096 * 2, 0.0f);
        std::vector<int16_t> in_s16(1536 * 2, 1000);
        std::vector<int16_t> out_s16(4096 * 2, 0);
        tubik_dsp_status_t st{};
        tubik_dsp_telemetry_t tel{};

        resampler_down.resample(hop.data(), 512);
        resampler_up.resample(hop.data(), 512);
        engine.process_hop(hop.data(), true, -1);
        tubik_dsp_process_interleaved_f32(c_dsp, in_f32.data(), 1536, out_f32.data(), 4096, &st);
        tubik_dsp_process_interleaved_s16(c_dsp, in_s16.data(), 1536, out_s16.data(), 4096, &st);

        AllocGuard guard;
        for (int i = 0; i < 64; ++i) {
            resampler_down.resample(hop.data(), 512);
            resampler_up.resample(hop.data(), 512);
            const float* pre = pf.pre_filter_input(hop.data());
            pf.apply_spectral_filter(pre, hop.data());
            engine.process_hop(hop.data(), true, 1);
        }
        for (int i = 0; i < 32; ++i) {
            tubik_dsp_set_enabled(c_dsp, (i % 2 == 0) ? 1 : 0);
            tubik_dsp_process_interleaved_f32(c_dsp, in_f32.data(), 1536, out_f32.data(), 4096, &st);
            tubik_dsp_process_interleaved_s16(c_dsp, in_s16.data(), 1536, out_s16.data(), 4096, &st);
            tubik_dsp_get_status(c_dsp, &st);
            tubik_dsp_telemetry(c_dsp, &tel);
        }
        tubik_dsp_reset(c_dsp);
        const uint64_t total = guard.total();
        tubik_dsp_destroy(c_dsp);
        std::printf("[zero-alloc] DSP + C-ABI fail-closed/disabled total allocs = %llu\n",
                    static_cast<unsigned long long>(total));
        if (total != 0) return 1;
    }

    // 2. Full C ABI with real ONNX models after warmup (non-ORT allocs must be 0)
    {
        std::vector<uint8_t> small;
        std::vector<uint8_t> vad;
        if (!read_file_bytes(assets_dir + "/fastenhancer_s_16k.onnx", small) ||
            !read_file_bytes(assets_dir + "/silero_vad.onnx", vad)) {
            std::fprintf(stderr, "Failed to read ONNX assets from %s\n", assets_dir.c_str());
            return 1;
        }

        tubik_dsp_config_t cfg;
        tubik_dsp_model_data_t models;
        tubik_dsp_config_init(&cfg);
        tubik_dsp_model_data_init(&models);
        cfg.input_sample_rate = 48000;
        cfg.input_channels = 2;
        cfg.output_sample_rate = 48000;
        cfg.output_channels = 2;
        models.primary_model_data = small.data();
        models.primary_model_size = small.size();
        models.vad_model_data = vad.data();
        models.vad_model_size = vad.size();

        tubik_dsp_t* dsp = tubik_dsp_create_from_memory(&cfg, &models);
        if (dsp == nullptr) return 1;

        std::vector<float> in_f32(1536 * 2, 0.1f);
        std::vector<float> out_f32(4096 * 2, 0.0f);
        std::vector<int16_t> in_s16(1536 * 2, 1000);
        std::vector<int16_t> out_s16(4096 * 2, 0);
        tubik_dsp_status_t st{};

        for (int i = 0; i < 4; ++i) {
            tubik_dsp_process_interleaved_f32(dsp, in_f32.data(), 1536, out_f32.data(), 4096, &st);
            tubik_dsp_process_interleaved_s16(dsp, in_s16.data(), 1536, out_s16.data(), 4096, &st);
        }

        AllocGuard guard;
        for (int i = 0; i < 16; ++i) {
            tubik_dsp_process_interleaved_f32(dsp, in_f32.data(), 1536, out_f32.data(), 4096, &st);
            tubik_dsp_process_interleaved_s16(dsp, in_s16.data(), 1536, out_s16.data(), 4096, &st);
        }
        const uint64_t non_ort = guard.non_ort();
        const uint64_t total = guard.total();
        std::printf("[zero-alloc] Full C ABI + real ORT: tubik-dsp allocs = %llu (ORT internal = %llu)\n",
                    static_cast<unsigned long long>(non_ort),
                    static_cast<unsigned long long>(total));
        tubik_dsp_destroy(dsp);
        if (non_ort != 0) return 1;
    }

    std::printf("ALL ZERO-ALLOC TESTS PASSED\n");
    return 0;
}
