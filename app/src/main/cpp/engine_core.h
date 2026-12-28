#pragma once

#include <algorithm>
#include <cmath>
#include <condition_variable>
#include <cstdint>
#include <functional>
#include <future>
#include <mutex>
#include <queue>
#include <string>
#include <thread>
#include <vector>

#if defined(__ARM_NEON) || defined(__ARM_NEON__)
#include <arm_neon.h>
#define A52S_HAS_NEON 1
#else
#define A52S_HAS_NEON 0
#endif

namespace a52s_isp {

struct RgbFloat {
    float r;
    float g;
    float b;
};

struct ImageBufferF32 {
    int width = 0;
    int height = 0;
    // Interleaved linear RGB float buffer [r, g, b, r, g, b, ...]
    std::vector<float> data;

    ImageBufferF32() = default;
    ImageBufferF32(int w, int h) : width(w), height(h), data(static_cast<size_t>(w) * h * 3, 0.0f) {}

    inline float* pixel(int x, int y) {
        return &data[(static_cast<size_t>(y) * width + x) * 3];
    }

    inline const float* pixel(int x, int y) const {
        return &data[(static_cast<size_t>(y) * width + x) * 3];
    }
};

struct Hdr10PlusMetadata {
    float maxCllNits = 1000.0f;
    float maxFallNits = 220.0f;
    float kneePointX = 0.72f;
    float kneePointY = 0.80f;
    float bezierAnchors[9] = {0};
};

struct PipelineParams {
    bool enableHdr10Merge = true;
    bool enableMfnr = true;
    bool enableColorMatch = true;
    bool enableLocalToneMap = true;
    bool enableUpscale = false;
    bool enableDslrBokeh = true;
    int upscaleFactor = 2;        // 1, 2, 4, or 8 (cascaded multi-pass)
    float mfnrStrength = 0.78f;   // 0..1
    float hdrStrength = 0.85f;    // 0..1
    float shadowLift = 0.42f;     // 0..1
    float highlightRecovery = 0.62f; // 0..1
    float microContrast = 0.42f;  // 0..1
    float colorMatchStrength = 0.80f; // 0..1
    float sharpenStrength = 0.58f; // 0..1
    float bokehStrength = 0.45f;  // 0..1 optical DSLR background falloff
    float saturation = 1.10f;     // 0.5..1.8
    float temperatureShift = 0.0f; // -1..1
    int colorProfileId = 1;       // 0=DSLR Natural, 1=Leica M, 2=Kodak Portra, 3=Zeiss Cinema, 4=Fuji Velvia
    int targetThreads = 8;        // Snapdragon 778G: 1x A78 Prime + 3x A78 Perf + 4x A55 Eff
};

struct PipelineMetrics {
    double hdrMs = 0.0;
    double mfnrMs = 0.0;
    double colorMs = 0.0;
    double ltmMs = 0.0;
    double upscaleMs = 0.0;
    double totalMs = 0.0;
    int threadsUsed = 0;
    bool neonEnabled = (A52S_HAS_NEON == 1);
    float estimatedSnrGainDb = 0.0f;
    int outputWidth = 0;
    int outputHeight = 0;
    Hdr10PlusMetadata hdrMeta;
};

// Lightweight lock-free-friendly thread pool tuned for Snapdragon 778G octa-core topology.
class ThreadPool {
public:
    explicit ThreadPool(int threadCount = 0);
    ~ThreadPool();

    ThreadPool(const ThreadPool&) = delete;
    ThreadPool& operator=(const ThreadPool&) = delete;

    void parallelFor(int begin, int end, const std::function<void(int, int)>& task);
    int workerCount() const { return static_cast<int>(workers_.size()); }

private:
    std::vector<std::thread> workers_;
    std::queue<std::function<void()>> tasks_;
    std::mutex mutex_;
    std::condition_variable cv_;
    bool stop_ = false;
};

inline float clampf(float v, float lo, float hi) {
    return std::max(lo, std::min(hi, v));
}

inline float srgbToLinear(float c) {
    c = clampf(c, 0.0f, 1.0f);
    return (c <= 0.04045f) ? (c / 12.92f) : std::pow((c + 0.055f) / 1.055f, 2.4f);
}

inline float linearToSrgb(float c) {
    c = clampf(c, 0.0f, 1.0f);
    return (c <= 0.0031308f) ? (c * 12.92f) : (1.055f * std::pow(c, 1.0f / 2.4f) - 0.055f);
}

inline float luminanceLinear(float r, float g, float b) {
    // BT.2020 luminance weights for wide-gamut HDR10+ accuracy
    return 0.2627f * r + 0.6780f * g + 0.0593f * b;
}

ImageBufferF32 rgba8ToLinearF32(const uint32_t* pixels, int width, int height, ThreadPool& pool);
void linearF32ToRgba8(const ImageBufferF32& src, uint32_t* outPixels, ThreadPool& pool);

} // namespace a52s_isp
