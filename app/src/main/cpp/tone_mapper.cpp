#include "tone_mapper.h"

namespace a52s_isp {

namespace {

inline float acesFilmic(float x) {
    // Narkowicz ACES approximation scaled for crisp DSLR toe and shoulder
    const float a = 2.51f;
    const float b = 0.03f;
    const float c = 2.43f;
    const float d = 0.59f;
    const float e = 0.14f;
    return clampf((x * (a * x + b)) / (x * (c * x + d) + e), 0.0f, 1.0f);
}

} // namespace

void LocalToneMapper::apply(
    ImageBufferF32& img,
    float shadowLift,
    float highlightRecovery,
    float microContrast,
    ThreadPool& pool
) {
    const int w = img.width;
    const int h = img.height;
    std::vector<float> luma(static_cast<size_t>(w) * h, 0.0f);
    std::vector<float> blurH(static_cast<size_t>(w) * h, 0.0f);
    std::vector<float> base(static_cast<size_t>(w) * h, 0.0f);

    pool.parallelFor(0, h, [&](int y0, int y1) {
        for (int y = y0; y < y1; ++y) {
            const float* row = img.pixel(0, y);
            const size_t offset = static_cast<size_t>(y) * w;
            for (int x = 0; x < w; ++x) {
                luma[offset + x] = luminanceLinear(row[x * 3], row[x * 3 + 1], row[x * 3 + 2]);
            }
        }
    });

    // Separable sliding-window box blur approximates smooth illumination envelope (fast O(N))
    const int radius = std::max(4, std::min(18, std::min(w, h) / 48));
    pool.parallelFor(0, h, [&](int y0, int y1) {
        for (int y = y0; y < y1; ++y) {
            const size_t offset = static_cast<size_t>(y) * w;
            float sum = 0.0f;
            for (int dx = -radius; dx <= radius; ++dx) {
                sum += luma[offset + std::max(0, std::min(w - 1, dx))];
            }
            const float inv = 1.0f / static_cast<float>(2 * radius + 1);
            blurH[offset] = sum * inv;
            for (int x = 1; x < w; ++x) {
                const int xOut = std::max(0, x - radius - 1);
                const int xIn = std::min(w - 1, x + radius);
                sum += luma[offset + xIn] - luma[offset + xOut];
                blurH[offset + x] = sum * inv;
            }
        }
    });

    pool.parallelFor(0, w, [&](int x0, int x1) {
        const float inv = 1.0f / static_cast<float>(2 * radius + 1);
        for (int x = x0; x < x1; ++x) {
            float sum = 0.0f;
            for (int dy = -radius; dy <= radius; ++dy) {
                sum += blurH[static_cast<size_t>(std::max(0, std::min(h - 1, dy))) * w + x];
            }
            base[x] = sum * inv;
            for (int y = 1; y < h; ++y) {
                const int yOut = std::max(0, y - radius - 1);
                const int yIn = std::min(h - 1, y + radius);
                sum += blurH[static_cast<size_t>(yIn) * w + x] - blurH[static_cast<size_t>(yOut) * w + x];
                base[static_cast<size_t>(y) * w + x] = sum * inv;
            }
        }
    });

    const float sh = clampf(shadowLift, 0.0f, 1.0f);
    const float hl = clampf(highlightRecovery, 0.0f, 1.0f);
    const float mc = clampf(microContrast, 0.0f, 1.0f);

    pool.parallelFor(0, h, [&](int y0, int y1) {
        for (int y = y0; y < y1; ++y) {
            const size_t offset = static_cast<size_t>(y) * w;
            for (int x = 0; x < w; ++x) {
                float* p = img.pixel(x, y);
                const float yCur = std::max(1e-4f, luma[offset + x]);
                const float yBase = std::max(1e-4f, base[offset + x]);
                const float detail = yCur / yBase;

                // Shadow lift curve (strongest when yBase < 0.25)
                const float shadowWeight = std::pow(1.0f - clampf(yBase, 0.0f, 1.0f), 2.4f);
                const float shadowGain = 1.0f + sh * 1.15f * shadowWeight;

                // Highlight rolloff compression (strongest when yBase > 0.60)
                const float highWeight = std::pow(clampf((yBase - 0.35f) / 0.65f, 0.0f, 1.0f), 2.0f);
                const float highGain = 1.0f - hl * 0.34f * highWeight;

                // Boost micro-contrast around base ratio
                const float boostedDetail = std::pow(clampf(detail, 0.25f, 4.0f), 1.0f + mc * 0.55f);
                const float targetY = yBase * shadowGain * highGain * boostedDetail;
                const float ratio = clampf(targetY / yCur, 0.4f, 3.2f);

                // ACES Filmic shoulder protects specular clouds & skin highlights
                const float r = acesFilmic(p[0] * ratio * 1.08f);
                const float g = acesFilmic(p[1] * ratio * 1.08f);
                const float b = acesFilmic(p[2] * ratio * 1.08f);

                p[0] = clampf(p[0] * 0.18f + r * 0.82f, 0.0f, 1.0f);
                p[1] = clampf(p[1] * 0.18f + g * 0.82f, 0.0f, 1.0f);
                p[2] = clampf(p[2] * 0.18f + b * 0.82f, 0.0f, 1.0f);
            }
        }
    });
}

} // namespace a52s_isp
