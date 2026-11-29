#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

#include "onnxruntime_c_api.h"

namespace tubik_dsp {

const OrtApi* ort_api() noexcept;
OrtEnv* shared_ort_env() noexcept;

inline bool ort_ok(OrtStatus* status) noexcept {
    if (status == nullptr) return true;
    ort_api()->ReleaseStatus(status);
    return false;
}

struct OrtTensorMeta {
    std::string name;
    std::vector<int64_t> shape;
};

class OrtSessionWrapper {
public:
    static std::unique_ptr<OrtSessionWrapper> create_from_memory(
        const void* model_data,
        size_t model_size,
        int intra_op_threads,
        bool enable_xnnpack);

    ~OrtSessionWrapper();

    OrtSessionWrapper(const OrtSessionWrapper&) = delete;
    OrtSessionWrapper& operator=(const OrtSessionWrapper&) = delete;

    OrtSession* session() const noexcept { return session_; }
    OrtMemoryInfo* cpu_mem_info() const noexcept { return cpu_mem_info_; }
    bool xnnpack_enabled() const noexcept { return xnnpack_enabled_; }
    const std::vector<OrtTensorMeta>& inputs() const noexcept { return inputs_; }
    const std::vector<OrtTensorMeta>& outputs() const noexcept { return outputs_; }

    OrtValue* create_float_tensor(
        float* data,
        size_t element_count,
        const int64_t* shape,
        size_t shape_len) const noexcept;

    OrtValue* create_int64_tensor(
        int64_t* data,
        size_t element_count,
        const int64_t* shape,
        size_t shape_len) const noexcept;

private:
    OrtSessionWrapper() = default;
    bool inspect_io();

    OrtSession* session_ = nullptr;
    OrtMemoryInfo* cpu_mem_info_ = nullptr;
    bool xnnpack_enabled_ = false;
    std::vector<OrtTensorMeta> inputs_;
    std::vector<OrtTensorMeta> outputs_;
};

}  // namespace tubik_dsp
