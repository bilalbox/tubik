#include "ort_session.h"

#include <cstdlib>
#include <mutex>

namespace tubik_dsp {

namespace {
OrtEnv* g_ort_env = nullptr;
std::once_flag g_ort_env_once;

void release_shared_ort_env() {
    if (g_ort_env != nullptr) {
        ort_api()->ReleaseEnv(g_ort_env);
        g_ort_env = nullptr;
    }
}

OrtSessionOptions* build_base_options(int intra_op_threads) noexcept {
    const OrtApi* api = ort_api();
    OrtSessionOptions* opts = nullptr;
    if (!ort_ok(api->CreateSessionOptions(&opts)) || opts == nullptr) return nullptr;

    const int threads = (intra_op_threads > 0) ? intra_op_threads : 1;
    if (!ort_ok(api->SetIntraOpNumThreads(opts, threads)) ||
        !ort_ok(api->SetInterOpNumThreads(opts, 1)) ||
        !ort_ok(api->SetSessionGraphOptimizationLevel(opts, ORT_ENABLE_ALL)) ||
        !ort_ok(api->EnableMemPattern(opts)) ||
        !ort_ok(api->EnableCpuMemArena(opts))) {
        api->ReleaseSessionOptions(opts);
        return nullptr;
    }
    ort_ok(api->AddSessionConfigEntry(opts, "session.intra_op.allow_spinning", "0"));
    return opts;
}

bool read_tensor_metas(
    OrtSession* session,
    bool is_input,
    std::vector<OrtTensorMeta>& out_metas) {
    const OrtApi* api = ort_api();
    OrtAllocator* allocator = nullptr;
    if (!ort_ok(api->GetAllocatorWithDefaultOptions(&allocator)) || allocator == nullptr) {
        return false;
    }

    size_t count = 0;
    OrtStatus* st = is_input
        ? api->SessionGetInputCount(session, &count)
        : api->SessionGetOutputCount(session, &count);
    if (!ort_ok(st)) return false;

    out_metas.clear();
    out_metas.reserve(count);
    for (size_t i = 0; i < count; ++i) {
        char* name_cstr = nullptr;
        st = is_input
            ? api->SessionGetInputName(session, i, allocator, &name_cstr)
            : api->SessionGetOutputName(session, i, allocator, &name_cstr);
        if (!ort_ok(st) || name_cstr == nullptr) return false;
        std::string name(name_cstr);
        ort_ok(api->AllocatorFree(allocator, name_cstr));

        OrtTypeInfo* type_info = nullptr;
        st = is_input
            ? api->SessionGetInputTypeInfo(session, i, &type_info)
            : api->SessionGetOutputTypeInfo(session, i, &type_info);
        if (!ort_ok(st) || type_info == nullptr) return false;

        const OrtTensorTypeAndShapeInfo* tensor_info = nullptr;
        std::vector<int64_t> shape;
        if (ort_ok(api->CastTypeInfoToTensorInfo(type_info, &tensor_info)) &&
            tensor_info != nullptr) {
            size_t dims_count = 0;
            if (ort_ok(api->GetDimensionsCount(tensor_info, &dims_count)) && dims_count > 0) {
                shape.resize(dims_count, 0);
                if (!ort_ok(api->GetDimensions(tensor_info, shape.data(), dims_count))) {
                    api->ReleaseTypeInfo(type_info);
                    return false;
                }
            }
        }
        api->ReleaseTypeInfo(type_info);
        out_metas.push_back(OrtTensorMeta{std::move(name), std::move(shape)});
    }
    return true;
}
}  // namespace

const OrtApi* ort_api() noexcept {
    static const OrtApi* kApi = OrtGetApiBase()->GetApi(ORT_API_VERSION);
    return kApi;
}

OrtEnv* shared_ort_env() noexcept {
    std::call_once(g_ort_env_once, []() {
        const OrtApi* api = ort_api();
        if (api != nullptr) {
            if (ort_ok(api->CreateEnv(ORT_LOGGING_LEVEL_WARNING, "tubik_dsp", &g_ort_env))) {
                std::atexit(release_shared_ort_env);
            } else {
                g_ort_env = nullptr;
            }
        }
    });
    return g_ort_env;
}

std::unique_ptr<OrtSessionWrapper> OrtSessionWrapper::create_from_memory(
    const void* model_data,
    size_t model_size,
    int intra_op_threads,
    bool enable_xnnpack) {
    if (model_data == nullptr || model_size == 0) return nullptr;
    OrtEnv* env = shared_ort_env();
    const OrtApi* api = ort_api();
    if (env == nullptr || api == nullptr) return nullptr;

    OrtSession* session = nullptr;
    bool xnnpack_used = false;

    if (enable_xnnpack) {
        OrtSessionOptions* xnn_opts = build_base_options(intra_op_threads);
        if (xnn_opts != nullptr) {
            if (ort_ok(api->SessionOptionsAppendExecutionProvider(
                    xnn_opts, "XNNPACK", nullptr, nullptr, 0))) {
                if (ort_ok(api->CreateSessionFromArray(
                        env, model_data, model_size, xnn_opts, &session))) {
                    xnnpack_used = true;
                } else {
                    session = nullptr;
                }
            }
            api->ReleaseSessionOptions(xnn_opts);
        }
    }

    if (session == nullptr) {
        OrtSessionOptions* cpu_opts = build_base_options(intra_op_threads);
        if (cpu_opts == nullptr) return nullptr;
        const bool ok =
            ort_ok(api->CreateSessionFromArray(env, model_data, model_size, cpu_opts, &session));
        api->ReleaseSessionOptions(cpu_opts);
        if (!ok || session == nullptr) return nullptr;
    }

    std::unique_ptr<OrtSessionWrapper> wrapper(new OrtSessionWrapper());
    wrapper->session_ = session;
    wrapper->xnnpack_enabled_ = xnnpack_used;

    if (!ort_ok(api->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &wrapper->cpu_mem_info_)) ||
        wrapper->cpu_mem_info_ == nullptr) {
        return nullptr;
    }
    if (!wrapper->inspect_io()) return nullptr;
    return wrapper;
}

OrtSessionWrapper::~OrtSessionWrapper() {
    const OrtApi* api = ort_api();
    if (api == nullptr) return;
    if (cpu_mem_info_ != nullptr) {
        api->ReleaseMemoryInfo(cpu_mem_info_);
        cpu_mem_info_ = nullptr;
    }
    if (session_ != nullptr) {
        api->ReleaseSession(session_);
        session_ = nullptr;
    }
}

bool OrtSessionWrapper::inspect_io() {
    return read_tensor_metas(session_, true, inputs_) &&
           read_tensor_metas(session_, false, outputs_);
}

OrtValue* OrtSessionWrapper::create_float_tensor(
    float* data,
    size_t element_count,
    const int64_t* shape,
    size_t shape_len) const noexcept {
    OrtValue* val = nullptr;
    if (!ort_ok(ort_api()->CreateTensorWithDataAsOrtValue(
            cpu_mem_info_,
            data,
            element_count * sizeof(float),
            shape,
            shape_len,
            ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT,
            &val))) {
        return nullptr;
    }
    return val;
}

OrtValue* OrtSessionWrapper::create_int64_tensor(
    int64_t* data,
    size_t element_count,
    const int64_t* shape,
    size_t shape_len) const noexcept {
    OrtValue* val = nullptr;
    if (!ort_ok(ort_api()->CreateTensorWithDataAsOrtValue(
            cpu_mem_info_,
            data,
            element_count * sizeof(int64_t),
            shape,
            shape_len,
            ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64,
            &val))) {
        return nullptr;
    }
    return val;
}

}  // namespace tubik_dsp
