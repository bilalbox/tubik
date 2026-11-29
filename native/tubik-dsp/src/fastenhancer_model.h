#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

#include "ort_session.h"

namespace tubik_dsp {

class SpeechModel {
public:
    virtual ~SpeechModel() = default;

    virtual bool is_loaded() const noexcept = 0;
    virtual int sample_rate() const noexcept = 0;
    virtual int hop_size() const noexcept = 0;
    virtual int latency_samples() const noexcept = 0;
    virtual int64_t hop_duration_ns() const noexcept {
        const int sr = sample_rate();
        const int hs = hop_size();
        if (sr <= 0 || hs <= 0) return 0;
        return (static_cast<int64_t>(hs) * 1000000000LL) / sr;
    }
    virtual bool xnnpack_enabled() const noexcept { return false; }

    /** Processes one [hop_size()] float hop from [in_hop] into [out_hop]. */
    virtual bool process_hop(const float* in_hop, float* out_hop) noexcept = 0;
    virtual void reset() noexcept = 0;
};

class FastEnhancerModel final : public SpeechModel {
public:
    static constexpr int kDefaultSampleRate = 16000;
    static constexpr int kHopSize = 512;

    static std::unique_ptr<FastEnhancerModel> create(
        const void* model_data,
        size_t model_size,
        int sample_rate = kDefaultSampleRate,
        int intra_op_threads = 1,
        bool enable_xnnpack = true);

    ~FastEnhancerModel() override;

    FastEnhancerModel(const FastEnhancerModel&) = delete;
    FastEnhancerModel& operator=(const FastEnhancerModel&) = delete;

    bool is_loaded() const noexcept override { return is_loaded_; }
    int sample_rate() const noexcept override { return sample_rate_; }
    int hop_size() const noexcept override { return kHopSize; }
    int latency_samples() const noexcept override { return model_hop_size_; }
    bool xnnpack_enabled() const noexcept override {
        return session_ != nullptr && session_->xnnpack_enabled();
    }

    bool process_hop(const float* in_hop, float* out_hop) noexcept override;
    void reset() noexcept override;

private:
    struct CacheBank {
        std::vector<float> data;
        OrtValue* value = nullptr;
    };

    struct CacheSlot {
        std::string in_name;
        std::string out_name;
        std::vector<int64_t> shape;
        CacheBank banks[2];
    };

    explicit FastEnhancerModel(int sample_rate);
    bool init(const void* model_data, size_t model_size, int intra_op_threads, bool enable_xnnpack);
    bool run_model_hop(const float* hop_slice, float* out_slice) noexcept;

    std::unique_ptr<OrtSessionWrapper> session_;
    int sample_rate_ = kDefaultSampleRate;
    int model_hop_size_ = kHopSize;
    int wav_in_size_ = kHopSize;
    bool is_loaded_ = false;
    int active_bank_ = 0;

    std::vector<float> wav_in_window_;
    std::vector<float> wav_in_buf_;
    std::vector<float> wav_out_buf_;
    OrtValue* wav_in_val_ = nullptr;
    OrtValue* wav_out_val_ = nullptr;
    std::vector<CacheSlot> caches_;
    OrtIoBinding* bindings_[2] = {nullptr, nullptr};
};

}  // namespace tubik_dsp
