#pragma once

#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <string>
#include <vector>

namespace tubik_dsp::test {

struct HopMeta {
    uint32_t valid_samples;
    uint32_t is_muted;
    uint32_t is_using_fallback;
    uint32_t starts_from_silence;
};

struct FixtureData {
    uint32_t sample_rate = 0;
    uint32_t hop_size = 0;
    uint32_t flags = 0;
    std::vector<float> in_samples;
    std::vector<float> out_samples;
    std::vector<HopMeta> hops_meta;
};

inline bool read_file_bytes(const std::string& path, std::vector<uint8_t>& out) {
    std::ifstream ifs(path, std::ios::binary | std::ios::ate);
    if (!ifs.is_open()) return false;
    const std::streamsize sz = ifs.tellg();
    if (sz < 0) return false;
    out.resize(static_cast<size_t>(sz));
    ifs.seekg(0, std::ios::beg);
    return ifs.read(reinterpret_cast<char*>(out.data()), sz).good();
}

inline bool read_fixture(const std::string& path, FixtureData& out) {
    std::vector<uint8_t> raw;
    if (!read_file_bytes(path, raw) || raw.size() < 32) return false;

    uint32_t hdr[8]{};
    std::memcpy(hdr, raw.data(), 32);
    if (hdr[0] != 0x54424B46u || hdr[1] != 1u) return false;

    out.sample_rate = hdr[2];
    out.hop_size = hdr[3];
    const uint32_t num_in = hdr[4];
    const uint32_t num_out = hdr[5];
    const uint32_t num_meta = hdr[6];
    out.flags = hdr[7];

    const size_t expected_bytes =
        32u + (static_cast<size_t>(num_in) + num_out) * 4u + static_cast<size_t>(num_meta) * 16u;
    if (raw.size() != expected_bytes) return false;

    const uint8_t* ptr = raw.data() + 32;
    out.in_samples.resize(num_in);
    if (num_in > 0) std::memcpy(out.in_samples.data(), ptr, static_cast<size_t>(num_in) * 4u);
    ptr += static_cast<size_t>(num_in) * 4u;

    out.out_samples.resize(num_out);
    if (num_out > 0) std::memcpy(out.out_samples.data(), ptr, static_cast<size_t>(num_out) * 4u);
    ptr += static_cast<size_t>(num_out) * 4u;

    out.hops_meta.resize(num_meta);
    if (num_meta > 0) std::memcpy(out.hops_meta.data(), ptr, static_cast<size_t>(num_meta) * 16u);
    return true;
}

inline float rms(const float* data, size_t count) {
    if (count == 0) return 0.0f;
    double sum = 0.0;
    for (size_t i = 0; i < count; ++i) {
        const double v = static_cast<double>(data[i]);
        sum += v * v;
    }
    return static_cast<float>(std::sqrt(sum / static_cast<double>(count)));
}

inline float rms_diff(const float* a, const float* b, size_t count) {
    if (count == 0) return 0.0f;
    double sum = 0.0;
    for (size_t i = 0; i < count; ++i) {
        const double d = static_cast<double>(a[i]) - static_cast<double>(b[i]);
        sum += d * d;
    }
    return static_cast<float>(std::sqrt(sum / static_cast<double>(count)));
}

inline float max_abs_diff(const float* a, const float* b, size_t count) {
    float m = 0.0f;
    for (size_t i = 0; i < count; ++i) {
        const float d = std::abs(a[i] - b[i]);
        if (d > m) m = d;
    }
    return m;
}

inline bool all_strict_zero(const float* a, size_t count) {
    for (size_t i = 0; i < count; ++i) {
        if (a[i] != 0.0f) return false;
    }
    return true;
}

#define TUBIK_CHECK(cond)                                                                      \
    do {                                                                                       \
        if (!(cond)) {                                                                         \
            std::fprintf(stderr, "CHECK FAILED at %s:%d: %s\n", __FILE__, __LINE__, #cond);    \
            return false;                                                                      \
        }                                                                                      \
    } while (0)

}  // namespace tubik_dsp::test
