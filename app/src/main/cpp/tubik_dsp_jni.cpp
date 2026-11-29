#include <jni.h>
#include <stdint.h>

#include "tubik_dsp.h"

namespace {

struct JniDspHandle {
    tubik_dsp_t* dsp = nullptr;
    int32_t in_channels = 1;
    int32_t out_channels = 1;
};

struct ByteArrayPin {
    JNIEnv* env = nullptr;
    jbyteArray arr = nullptr;
    jbyte* ptr = nullptr;
    jsize len = 0;

    ByteArrayPin(JNIEnv* e, jbyteArray a) : env(e), arr(a) {
        if (arr != nullptr) {
            len = env->GetArrayLength(arr);
            if (len > 0) {
                ptr = env->GetByteArrayElements(arr, nullptr);
            }
        }
    }

    ~ByteArrayPin() {
        if (ptr != nullptr && arr != nullptr) {
            env->ReleaseByteArrayElements(arr, ptr, JNI_ABORT);
        }
    }

    ByteArrayPin(const ByteArrayPin&) = delete;
    ByteArrayPin& operator=(const ByteArrayPin&) = delete;
};

void write_status_array(JNIEnv* env, jintArray out_status, const tubik_dsp_status_t& st) noexcept {
    if (out_status == nullptr) return;
    const jsize len = env->GetArrayLength(out_status);
    if (len < 6) return;
    jint buf[6] = {
        static_cast<jint>(st.sample_rate),
        static_cast<jint>(st.hop_size),
        static_cast<jint>(st.latency_samples),
        static_cast<jint>(st.is_muted_overload),
        static_cast<jint>(st.is_using_fallback),
        static_cast<jint>(st.starts_from_silence),
    };
    env->SetIntArrayRegion(out_status, 0, 6, buf);
}

jlong JNICALL nativeCreate(
    JNIEnv* env,
    jclass /* clazz */,
    jbyteArray primaryModel,
    jbyteArray fallbackModel,
    jbyteArray vadModel,
    jint inputSampleRate,
    jint inputChannels,
    jint outputSampleRate,
    jint outputChannels,
    jint intraOpThreads,
    jboolean enableXnnpack,
    jboolean enablePostFilter,
    jboolean requireVadGate,
    jint overloadSustainHops,
    jint downshiftSustainHops,
    jboolean initialEnabled,
    jfloat initialPlaybackSpeed) {
    ByteArrayPin primary_pin(env, primaryModel);
    ByteArrayPin fallback_pin(env, fallbackModel);
    ByteArrayPin vad_pin(env, vadModel);

    tubik_dsp_config_t cfg;
    tubik_dsp_config_init(&cfg);
    cfg.input_sample_rate = inputSampleRate;
    cfg.input_channels = inputChannels;
    cfg.output_sample_rate = outputSampleRate;
    cfg.output_channels = outputChannels;
    cfg.intra_op_threads = intraOpThreads;
    cfg.enable_xnnpack = (enableXnnpack == JNI_TRUE) ? 1 : 0;
    cfg.enable_post_filter = (enablePostFilter == JNI_TRUE) ? 1 : 0;
    cfg.overload_sustain_hops = overloadSustainHops;
    cfg.downshift_sustain_hops = downshiftSustainHops;
    cfg.initial_enabled = (initialEnabled == JNI_TRUE) ? 1 : 0;
    cfg.initial_playback_speed = initialPlaybackSpeed;

    tubik_dsp_model_data_t models;
    tubik_dsp_model_data_init(&models);
    models.primary_model_data = primary_pin.ptr;
    models.primary_model_size = static_cast<size_t>(primary_pin.len > 0 ? primary_pin.len : 0);
    models.fallback_model_data = fallback_pin.ptr;
    models.fallback_model_size = static_cast<size_t>(fallback_pin.len > 0 ? fallback_pin.len : 0);
    models.vad_model_data = vad_pin.ptr;
    models.vad_model_size = static_cast<size_t>(vad_pin.len > 0 ? vad_pin.len : 0);
    models.require_vad_gate = (requireVadGate == JNI_TRUE) ? 1 : 0;

    tubik_dsp_t* dsp = tubik_dsp_create_from_memory(&cfg, &models);
    if (dsp == nullptr) return 0;

    auto* holder = new JniDspHandle{dsp, inputChannels, outputChannels};
    return reinterpret_cast<jlong>(holder);
}

jint JNICALL nativeProcessBuffer(
    JNIEnv* env,
    jclass /* clazz */,
    jlong handlePtr,
    jobject inDirectBuf,
    jint inOffsetBytes,
    jint inFrames,
    jboolean isFloatPcm,
    jobject outDirectBuf,
    jint outOffsetBytes,
    jint outCapacityFrames,
    jintArray outStatus) {
    auto* holder = reinterpret_cast<JniDspHandle*>(handlePtr);
    if (holder == nullptr || holder->dsp == nullptr) return -1;
    if (inDirectBuf == nullptr || outDirectBuf == nullptr) return -1;
    if (inOffsetBytes < 0 || inFrames < 0 || outOffsetBytes < 0 || outCapacityFrames < 0) return -1;

    const auto* in_base = static_cast<const uint8_t*>(env->GetDirectBufferAddress(inDirectBuf));
    auto* out_base = static_cast<uint8_t*>(env->GetDirectBufferAddress(outDirectBuf));
    if (in_base == nullptr || out_base == nullptr) return -1;

    const jlong in_cap = env->GetDirectBufferCapacity(inDirectBuf);
    const jlong out_cap = env->GetDirectBufferCapacity(outDirectBuf);
    const jlong sample_bytes = (isFloatPcm == JNI_TRUE) ? 4 : 2;
    const jlong in_need =
        static_cast<jlong>(inOffsetBytes) +
        static_cast<jlong>(inFrames) * static_cast<jlong>(holder->in_channels) * sample_bytes;
    const jlong out_need =
        static_cast<jlong>(outOffsetBytes) +
        static_cast<jlong>(outCapacityFrames) * static_cast<jlong>(holder->out_channels) * sample_bytes;
    if (in_need > in_cap || out_need > out_cap) return -1;

    tubik_dsp_status_t status{};
    int32_t produced = -1;
    if (isFloatPcm == JNI_TRUE) {
        const auto* in_ptr = reinterpret_cast<const float*>(in_base + inOffsetBytes);
        auto* out_ptr = reinterpret_cast<float*>(out_base + outOffsetBytes);
        produced = tubik_dsp_process_interleaved_f32(
            holder->dsp, in_ptr, inFrames, out_ptr, outCapacityFrames, &status);
    } else {
        const auto* in_ptr = reinterpret_cast<const int16_t*>(in_base + inOffsetBytes);
        auto* out_ptr = reinterpret_cast<int16_t*>(out_base + outOffsetBytes);
        produced = tubik_dsp_process_interleaved_s16(
            holder->dsp, in_ptr, inFrames, out_ptr, outCapacityFrames, &status);
    }
    write_status_array(env, outStatus, status);
    return static_cast<jint>(produced);
}

jint JNICALL nativeDrainBuffer(
    JNIEnv* env,
    jclass /* clazz */,
    jlong handlePtr,
    jboolean isFloatPcm,
    jobject outDirectBuf,
    jint outOffsetBytes,
    jint outCapacityFrames,
    jintArray outStatus) {
    auto* holder = reinterpret_cast<JniDspHandle*>(handlePtr);
    if (holder == nullptr || holder->dsp == nullptr) return -1;
    if (outDirectBuf == nullptr || outOffsetBytes < 0 || outCapacityFrames < 0) return -1;

    auto* out_base = static_cast<uint8_t*>(env->GetDirectBufferAddress(outDirectBuf));
    if (out_base == nullptr) return -1;

    const jlong out_cap = env->GetDirectBufferCapacity(outDirectBuf);
    const jlong sample_bytes = (isFloatPcm == JNI_TRUE) ? 4 : 2;
    const jlong out_need =
        static_cast<jlong>(outOffsetBytes) +
        static_cast<jlong>(outCapacityFrames) * static_cast<jlong>(holder->out_channels) * sample_bytes;
    if (out_need > out_cap) return -1;

    tubik_dsp_status_t status{};
    int32_t produced = -1;
    if (isFloatPcm == JNI_TRUE) {
        auto* out_ptr = reinterpret_cast<float*>(out_base + outOffsetBytes);
        produced = tubik_dsp_drain(holder->dsp, out_ptr, outCapacityFrames, &status);
    } else {
        auto* out_ptr = reinterpret_cast<int16_t*>(out_base + outOffsetBytes);
        produced = tubik_dsp_drain_s16(holder->dsp, out_ptr, outCapacityFrames, &status);
    }
    write_status_array(env, outStatus, status);
    return static_cast<jint>(produced);
}

void JNICALL nativeReset(JNIEnv* /* env */, jclass /* clazz */, jlong handlePtr) {
    auto* holder = reinterpret_cast<JniDspHandle*>(handlePtr);
    if (holder != nullptr && holder->dsp != nullptr) {
        tubik_dsp_reset(holder->dsp);
    }
}

void JNICALL nativeSetEnabled(
    JNIEnv* /* env */,
    jclass /* clazz */,
    jlong handlePtr,
    jboolean enabled) {
    auto* holder = reinterpret_cast<JniDspHandle*>(handlePtr);
    if (holder != nullptr && holder->dsp != nullptr) {
        tubik_dsp_set_enabled(holder->dsp, (enabled == JNI_TRUE) ? 1 : 0);
    }
}

void JNICALL nativeSetPlaybackSpeed(
    JNIEnv* /* env */,
    jclass /* clazz */,
    jlong handlePtr,
    jfloat speed) {
    auto* holder = reinterpret_cast<JniDspHandle*>(handlePtr);
    if (holder != nullptr && holder->dsp != nullptr) {
        tubik_dsp_set_playback_speed(holder->dsp, speed);
    }
}

jfloat JNICALL nativeClampPlaybackSpeed(
    JNIEnv* /* env */,
    jclass /* clazz */,
    jfloat speed,
    jboolean musicRemovalEnabled) {
    return tubik_dsp_clamp_playback_speed(speed, (musicRemovalEnabled == JNI_TRUE) ? 1 : 0);
}

void JNICALL nativeGetStatus(
    JNIEnv* env,
    jclass /* clazz */,
    jlong handlePtr,
    jintArray outStatus) {
    auto* holder = reinterpret_cast<JniDspHandle*>(handlePtr);
    if (holder == nullptr || holder->dsp == nullptr) return;
    tubik_dsp_status_t status{};
    tubik_dsp_get_status(holder->dsp, &status);
    write_status_array(env, outStatus, status);
}

void JNICALL nativeDestroy(JNIEnv* /* env */, jclass /* clazz */, jlong handlePtr) {
    auto* holder = reinterpret_cast<JniDspHandle*>(handlePtr);
    if (holder != nullptr) {
        if (holder->dsp != nullptr) {
            tubik_dsp_destroy(holder->dsp);
            holder->dsp = nullptr;
        }
        delete holder;
    }
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* /* reserved */) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK || env == nullptr) {
        return JNI_ERR;
    }

    jclass bridgeCls = env->FindClass("com/github/libretube/player/NativeMusicRemovalBridge");
    if (bridgeCls == nullptr) {
        return JNI_ERR;
    }

    static const JNINativeMethod kMethods[] = {
        {const_cast<char*>("nativeCreate"),
         const_cast<char*>("([B[B[BIIIIIZZZIIZF)J"),
         reinterpret_cast<void*>(nativeCreate)},
        {const_cast<char*>("nativeProcessBuffer"),
         const_cast<char*>("(JLjava/nio/ByteBuffer;IIZLjava/nio/ByteBuffer;II[I)I"),
         reinterpret_cast<void*>(nativeProcessBuffer)},
        {const_cast<char*>("nativeDrainBuffer"),
         const_cast<char*>("(JZLjava/nio/ByteBuffer;II[I)I"),
         reinterpret_cast<void*>(nativeDrainBuffer)},
        {const_cast<char*>("nativeReset"),
         const_cast<char*>("(J)V"),
         reinterpret_cast<void*>(nativeReset)},
        {const_cast<char*>("nativeSetEnabled"),
         const_cast<char*>("(JZ)V"),
         reinterpret_cast<void*>(nativeSetEnabled)},
        {const_cast<char*>("nativeSetPlaybackSpeed"),
         const_cast<char*>("(JF)V"),
         reinterpret_cast<void*>(nativeSetPlaybackSpeed)},
        {const_cast<char*>("nativeClampPlaybackSpeed"),
         const_cast<char*>("(FZ)F"),
         reinterpret_cast<void*>(nativeClampPlaybackSpeed)},
        {const_cast<char*>("nativeGetStatus"),
         const_cast<char*>("(J[I)V"),
         reinterpret_cast<void*>(nativeGetStatus)},
        {const_cast<char*>("nativeDestroy"),
         const_cast<char*>("(J)V"),
         reinterpret_cast<void*>(nativeDestroy)},
    };

    if (env->RegisterNatives(bridgeCls, kMethods, sizeof(kMethods) / sizeof(kMethods[0])) < 0) {
        env->DeleteLocalRef(bridgeCls);
        return JNI_ERR;
    }

    env->DeleteLocalRef(bridgeCls);
    return JNI_VERSION_1_6;
}
