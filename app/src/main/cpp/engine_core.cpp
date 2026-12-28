#include "engine_core.h"

#include <chrono>

#if defined(__linux__) && !defined(__APPLE__)
#include <sched.h>
#endif

namespace a52s_isp {

ThreadPool::ThreadPool(int threadCount) {
    const unsigned hw = std::thread::hardware_concurrency();
    const int count = threadCount > 0 ? threadCount : std::max(2, static_cast<int>(hw == 0 ? 4 : hw));
    workers_.reserve(count);
    for (int i = 0; i < count; ++i) {
        workers_.emplace_back([this, i]() {
            // Optional affinity pinning for Snapdragon 778G big cores (CPUs 4..7) on heavy threads
#if defined(__ANDROID__) && defined(__aarch64__)
            cpu_set_t cpuset;
            CPU_ZERO(&cpuset);
            // Prefer prime/performance cores (4-7) first, then wrap to efficiency cores (0-3)
            int targetCpu = (i < 4) ? (7 - i) : (3 - (i % 4));
            CPU_SET(targetCpu, &cpuset);
            sched_setaffinity(0, sizeof(cpu_set_t), &cpuset);
#else
            (void)i;
#endif
            while (true) {
                std::function<void()> task;
                {
                    std::unique_lock<std::mutex> lock(mutex_);
                    cv_.wait(lock, [this]() { return stop_ || !tasks_.empty(); });
                    if (stop_ && tasks_.empty()) return;
                    task = std::move(tasks_.front());
                    tasks_.pop();
                }
                task();
            }
        });
    }
}

ThreadPool::~ThreadPool() {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        stop_ = true;
    }
    cv_.notify_all();
    for (auto& w : workers_) {
        if (w.joinable()) w.join();
    }
}

void ThreadPool::parallelFor(int begin, int end, const std::function<void(int, int)>& task) {
    const int total = end - begin;
    if (total <= 0) return;
    const int nWorkers = std::max(1, std::min(workerCount(), total));
    const int chunk = (total + nWorkers - 1) / nWorkers;

    std::vector<std::future<void>> futures;
    futures.reserve(nWorkers);

    for (int t = 0; t < nWorkers; ++t) {
        const int s = begin + t * chunk;
        const int e = std::min(end, s + chunk);
        if (s >= e) break;

        auto promise = std::make_shared<std::promise<void>>();
        futures.push_back(promise->get_future());
        {
            std::lock_guard<std::mutex> lock(mutex_);
            tasks_.emplace([task, s, e, promise]() {
                task(s, e);
                promise->set_value();
            });
        }
    }
    cv_.notify_all();
    for (auto& f : futures) f.get();
}

ImageBufferF32 rgba8ToLinearF32(const uint32_t* pixels, int width, int height, ThreadPool& pool) {
    ImageBufferF32 buf(width, height);
    // Precomputed 256-entry inverse sRGB LUT eliminates per-pixel std::pow()
    static float lut[256];
    static bool initialized = false;
    if (!initialized) {
        for (int i = 0; i < 256; ++i) {
            lut[i] = srgbToLinear(static_cast<float>(i) / 255.0f);
        }
        initialized = true;
    }

    pool.parallelFor(0, height, [&](int y0, int y1) {
        for (int y = y0; y < y1; ++y) {
            const uint32_t* row = pixels + static_cast<size_t>(y) * width;
            float* dst = buf.pixel(0, y);
            for (int x = 0; x < width; ++x) {
                const uint32_t c = row[x];
                // Android ARGB_8888 memory layout (little-endian RGBA bytes)
                const uint8_t r = static_cast<uint8_t>(c & 0xFFu);
                const uint8_t g = static_cast<uint8_t>((c >> 8) & 0xFFu);
                const uint8_t b = static_cast<uint8_t>((c >> 16) & 0xFFu);
                dst[x * 3 + 0] = lut[r];
                dst[x * 3 + 1] = lut[g];
                dst[x * 3 + 2] = lut[b];
            }
        }
    });
    return buf;
}

void linearF32ToRgba8(const ImageBufferF32& src, uint32_t* outPixels, ThreadPool& pool) {
    const int width = src.width;
    const int height = src.height;
    static uint8_t srgbLut[4096];
    static bool initialized = false;
    if (!initialized) {
        for (int i = 0; i < 4096; ++i) {
            const float lin = static_cast<float>(i) / 4095.0f;
            srgbLut[i] = static_cast<uint8_t>(clampf(linearToSrgb(lin) * 255.0f + 0.5f, 0.0f, 255.0f));
        }
        initialized = true;
    }

    pool.parallelFor(0, height, [&](int y0, int y1) {
        for (int y = y0; y < y1; ++y) {
            const float* row = src.pixel(0, y);
            uint32_t* dst = outPixels + static_cast<size_t>(y) * width;
            for (int x = 0; x < width; ++x) {
                const int ri = static_cast<int>(clampf(row[x * 3 + 0], 0.0f, 1.0f) * 4095.0f + 0.5f);
                const int gi = static_cast<int>(clampf(row[x * 3 + 1], 0.0f, 1.0f) * 4095.0f + 0.5f);
                const int bi = static_cast<int>(clampf(row[x * 3 + 2], 0.0f, 1.0f) * 4095.0f + 0.5f);
                dst[x] = (0xFFu << 24) |
                         (static_cast<uint32_t>(srgbLut[bi]) << 16) |
                         (static_cast<uint32_t>(srgbLut[gi]) << 8) |
                         static_cast<uint32_t>(srgbLut[ri]);
            }
        }
    });
}

} // namespace a52s_isp
