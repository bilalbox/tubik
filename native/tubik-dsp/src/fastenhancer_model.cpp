#include "fastenhancer_model.h"

#include <algorithm>
#include <climits>
#include <cstdlib>
#include <cstring>

namespace tubik_dsp {

namespace {
int last_positive_dim_or(const std::vector<int64_t>& shape, int fallback) noexcept {
    if (shape.empty()) return fallback;
    const int64_t d = shape.back();
    return (d > 0) ? static_cast<int>(d) : fallback;
}

int parse_cache_index(const std::string& name) noexcept {
    constexpr const char* kPrefix = "cache_in_";
    constexpr size_t kPrefixLen = 9;
    if (name.compare(0, kPrefixLen, kPrefix) != 0) return INT_MAX;
    const char* s = name.c_str() + kPrefixLen;
    if (*s == '\0') return INT_MAX;
    char* end = nullptr;
    const long v = std::strtol(s, &end, 10);
    if (end == s || *end != '\0' || v < 0 || v > INT_MAX) return INT_MAX;
    return static_cast<int>(v);
}

const OrtTensorMeta* find_meta(const std::vector<OrtTensorMeta>& list, const char* name) noexcept {
    for (const auto& m : list) {
        if (m.name == name) return &m;
    }
    return nullptr;
}
}  // namespace

FastEnhancerModel::FastEnhancerModel(int sample_rate) : sample_rate_(sample_rate) {}

FastEnhancerModel::~FastEnhancerModel() {
    const OrtApi* api = ort_api();
    if (api != nullptr) {
        for (int b = 0; b < 2; ++b) {
            if (bindings_[b] != nullptr) {
                api->ReleaseIoBinding(bindings_[b]);
                bindings_[b] = nullptr;
            }
        }
        if (wav_in_val_ != nullptr) {
            api->ReleaseValue(wav_in_val_);
            wav_in_val_ = nullptr;
        }
        if (wav_out_val_ != nullptr) {
            api->ReleaseValue(wav_out_val_);
            wav_out_val_ = nullptr;
        }
        for (auto& slot : caches_) {
            for (int b = 0; b < 2; ++b) {
                if (slot.banks[b].value != nullptr) {
                    api->ReleaseValue(slot.banks[b].value);
                    slot.banks[b].value = nullptr;
                }
            }
        }
    }
}

std::unique_ptr<FastEnhancerModel> FastEnhancerModel::create(
    const void* model_data,
    size_t model_size,
    int sample_rate,
    int intra_op_threads,
    bool enable_xnnpack) {
    std::unique_ptr<FastEnhancerModel> model(new FastEnhancerModel(sample_rate));
    if (!model->init(model_data, model_size, intra_op_threads, enable_xnnpack)) {
        return nullptr;
    }
    return model;
}

bool FastEnhancerModel::init(
    const void* model_data,
    size_t model_size,
    int intra_op_threads,
    bool enable_xnnpack) {
    session_ = OrtSessionWrapper::create_from_memory(
        model_data, model_size, intra_op_threads, enable_xnnpack);
    if (session_ == nullptr) return false;

    const auto* wav_in_meta = find_meta(session_->inputs(), "wav_in");
    if (wav_in_meta == nullptr) return false;
    const auto* wav_out_meta = find_meta(session_->outputs(), "wav_out");

    const int in_size = last_positive_dim_or(wav_in_meta->shape, kHopSize);
    const int out_size = (wav_out_meta != nullptr)
        ? last_positive_dim_or(wav_out_meta->shape, in_size)
        : in_size;

    if (out_size <= 0 || (kHopSize % out_size) != 0) return false;
    if (in_size != out_size && in_size != out_size * 2) return false;

    wav_in_size_ = in_size;
    model_hop_size_ = out_size;

    wav_in_window_.assign(static_cast<size_t>(in_size), 0.0f);
    wav_in_buf_.assign(static_cast<size_t>(in_size), 0.0f);
    wav_out_buf_.assign(static_cast<size_t>(out_size), 0.0f);

    const int64_t in_shape[2] = {1, static_cast<int64_t>(in_size)};
    const int64_t out_shape[2] = {1, static_cast<int64_t>(out_size)};
    wav_in_val_ = session_->create_float_tensor(wav_in_buf_.data(), wav_in_buf_.size(), in_shape, 2);
    wav_out_val_ =
        session_->create_float_tensor(wav_out_buf_.data(), wav_out_buf_.size(), out_shape, 2);
    if (wav_in_val_ == nullptr || wav_out_val_ == nullptr) return false;

    std::vector<const OrtTensorMeta*> cache_inputs;
    for (const auto& m : session_->inputs()) {
        if (m.name.compare(0, 9, "cache_in_") == 0) {
            cache_inputs.push_back(&m);
        }
    }
    std::sort(cache_inputs.begin(), cache_inputs.end(), [](const auto* a, const auto* b) {
        return parse_cache_index(a->name) < parse_cache_index(b->name);
    });

    if (session_->outputs().size() < 1 + cache_inputs.size()) return false;

    caches_.resize(cache_inputs.size());
    for (size_t i = 0; i < cache_inputs.size(); ++i) {
        caches_[i].in_name = cache_inputs[i]->name;
        caches_[i].out_name = session_->outputs()[i + 1].name;
        caches_[i].shape.reserve(cache_inputs[i]->shape.size());
        size_t elem_count = 1;
        for (int64_t d : cache_inputs[i]->shape) {
            const int64_t dim = (d > 0) ? d : 1;
            caches_[i].shape.push_back(dim);
            elem_count *= static_cast<size_t>(dim);
        }
        for (int b = 0; b < 2; ++b) {
            caches_[i].banks[b].data.assign(elem_count, 0.0f);
            caches_[i].banks[b].value = session_->create_float_tensor(
                caches_[i].banks[b].data.data(),
                elem_count,
                caches_[i].shape.data(),
                caches_[i].shape.size());
            if (caches_[i].banks[b].value == nullptr) return false;
        }
    }

    const OrtApi* api = ort_api();
    for (int b = 0; b < 2; ++b) {
        if (!ort_ok(api->CreateIoBinding(session_->session(), &bindings_[b])) ||
            bindings_[b] == nullptr) {
            return false;
        }
        if (!ort_ok(api->BindInput(bindings_[b], "wav_in", wav_in_val_)) ||
            !ort_ok(api->BindOutput(bindings_[b], "wav_out", wav_out_val_))) {
            return false;
        }
        const int out_bank = b ^ 1;
        for (const auto& slot : caches_) {
            if (!ort_ok(api->BindInput(bindings_[b], slot.in_name.c_str(), slot.banks[b].value)) ||
                !ort_ok(api->BindOutput(
                    bindings_[b], slot.out_name.c_str(), slot.banks[out_bank].value))) {
                return false;
            }
        }
    }

    is_loaded_ = true;
    return true;
}

bool FastEnhancerModel::process_hop(const float* in_hop, float* out_hop) noexcept {
    if (!is_loaded_ || in_hop == nullptr || out_hop == nullptr) return false;
    for (int offset = 0; offset < kHopSize; offset += model_hop_size_) {
        if (!run_model_hop(in_hop + offset, out_hop + offset)) {
            return false;
        }
    }
    return true;
}

bool FastEnhancerModel::run_model_hop(const float* hop_slice, float* out_slice) noexcept {
    if (wav_in_size_ == model_hop_size_ * 2) {
        std::memmove(
            wav_in_window_.data(),
            wav_in_window_.data() + model_hop_size_,
            static_cast<size_t>(model_hop_size_) * sizeof(float));
        std::memcpy(
            wav_in_window_.data() + model_hop_size_,
            hop_slice,
            static_cast<size_t>(model_hop_size_) * sizeof(float));
    } else {
        std::memcpy(
            wav_in_window_.data(),
            hop_slice,
            static_cast<size_t>(model_hop_size_) * sizeof(float));
    }
    std::memcpy(
        wav_in_buf_.data(),
        wav_in_window_.data(),
        static_cast<size_t>(wav_in_size_) * sizeof(float));

    const OrtApi* api = ort_api();
    if (!ort_ok(api->RunWithBinding(session_->session(), nullptr, bindings_[active_bank_]))) {
        return false;
    }
    active_bank_ ^= 1;

    std::memcpy(
        out_slice,
        wav_out_buf_.data(),
        static_cast<size_t>(model_hop_size_) * sizeof(float));
    return true;
}

void FastEnhancerModel::reset() noexcept {
    std::fill(wav_in_window_.begin(), wav_in_window_.end(), 0.0f);
    std::fill(wav_in_buf_.begin(), wav_in_buf_.end(), 0.0f);
    std::fill(wav_out_buf_.begin(), wav_out_buf_.end(), 0.0f);
    for (auto& slot : caches_) {
        for (int b = 0; b < 2; ++b) {
            std::fill(slot.banks[b].data.begin(), slot.banks[b].data.end(), 0.0f);
        }
    }
    active_bank_ = 0;
}

}  // namespace tubik_dsp
