#include "upscaler.h"

namespace a52s_isp {

namespace {

inline float cubicCatmullRom(float t) {
    const float a = std::fabs(t);
    if (a <= 1.0f) return (1.5f * a - 2.5f) * a * a + 1.0f;
    if (a < 2.0f) return ((-0.5f * a + 2.5f) * a - 4.0f) * a + 2.0f;
    return 0.0f;
}

} // namespace

ImageBufferF32 HighResUpscaler::upscale(
    const ImageBufferF32& src,
    int factor,
    float sharpenStrength,
    ThreadPool& pool
) {
    const int requested = std::max(1, std::min(8, factor));
    if (requested == 1) {
        ImageBufferF32 copy = src;
        if (sharpenStrength > 0.02f) {
            applyAdaptiveSharpen(copy, sharpenStrength, pool);
        }
        return copy;
    }

    // Cascaded multi-pass pyramid (2x, 4x, 8x) preserves diagonal crispness with zero ringing halos
    ImageBufferF32 current = src;
    int remaining = requested;
    while (remaining >= 2) {
        if (std::max(current.width, current.height) * 2 > 7680) break;
        const int stepScale = (remaining == 3) ? 3 : 2;
        const int sw = current.width;
        const int sh = current.height;
        const int dw = sw * stepScale;
        const int dh = sh * stepScale;
        ImageBufferF32 dst(dw, dh);
        const ImageBufferF32& inRef = current;

        pool.parallelFor(0, dh, [&](int y0, int y1) {
            for (int y = y0; y < y1; ++y) {
                const float sy = (static_cast<float>(y) + 0.5f) / static_cast<float>(stepScale) - 0.5f;
                const int iy = static_cast<int>(std::floor(sy));
                const float fy = sy - static_cast<float>(iy);

                float wy[4];
                for (int k = -1; k <= 2; ++k) wy[k + 1] = cubicCatmullRom(fy - static_cast<float>(k));

                for (int x = 0; x < dw; ++x) {
                    const float sx = (static_cast<float>(x) + 0.5f) / static_cast<float>(stepScale) - 0.5f;
                    const int ix = static_cast<int>(std::floor(sx));
                    const float fx = sx - static_cast<float>(ix);

                    float wx[4];
                    for (int k = -1; k <= 2; ++k) wx[k + 1] = cubicCatmullRom(fx - static_cast<float>(k));

                    float outR = 0.0f, outG = 0.0f, outB = 0.0f;
                    float minR = 1.0f, minG = 1.0f, minB = 1.0f;
                    float maxR = 0.0f, maxG = 0.0f, maxB = 0.0f;

                    for (int ky = -1; ky <= 2; ++ky) {
                        const int py = std::max(0, std::min(sh - 1, iy + ky));
                        const float wky = wy[ky + 1];
                        for (int kx = -1; kx <= 2; ++kx) {
                            const int px = std::max(0, std::min(sw - 1, ix + kx));
                            const float wt = wky * wx[kx + 1];
                            const float* p = inRef.pixel(px, py);
                            outR += p[0] * wt;
                            outG += p[1] * wt;
                            outB += p[2] * wt;

                            if (kx >= 0 && kx <= 1 && ky >= 0 && ky <= 1) {
                                minR = std::min(minR, p[0]); maxR = std::max(maxR, p[0]);
                                minG = std::min(minG, p[1]); maxG = std::max(maxG, p[1]);
                                minB = std::min(minB, p[2]); maxB = std::max(maxB, p[2]);
                            }
                        }
                    }

                    float* o = dst.pixel(x, y);
                    o[0] = clampf(outR, minR, maxR);
                    o[1] = clampf(outG, minG, maxG);
                    o[2] = clampf(outB, minB, maxB);
                }
            }
        });

        current = std::move(dst);
        remaining /= stepScale;
    }

    if (sharpenStrength > 0.02f) {
        applyAdaptiveSharpen(current, sharpenStrength, pool);
    }
    return current;
}

void HighResUpscaler::applyAdaptiveSharpen(
    ImageBufferF32& img,
    float strength,
    ThreadPool& pool
) {
    const int w = img.width;
    const int h = img.height;
    const ImageBufferF32 src = img;
    const float amt = clampf(strength, 0.0f, 1.0f) * 1.15f;

    pool.parallelFor(1, h - 1, [&](int y0, int y1) {
        for (int y = y0; y < y1; ++y) {
            for (int x = 1; x < w - 1; ++x) {
                const float* c = src.pixel(x, y);
                const float* l = src.pixel(x - 1, y);
                const float* r = src.pixel(x + 1, y);
                const float* u = src.pixel(x, y - 1);
                const float* d = src.pixel(x, y + 1);

                const float minLum = std::min({luminanceLinear(c[0], c[1], c[2]),
                                               luminanceLinear(l[0], l[1], l[2]),
                                               luminanceLinear(r[0], r[1], r[2]),
                                               luminanceLinear(u[0], u[1], u[2]),
                                               luminanceLinear(d[0], d[1], d[2])});
                const float maxLum = std::max({luminanceLinear(c[0], c[1], c[2]),
                                               luminanceLinear(l[0], l[1], l[2]),
                                               luminanceLinear(r[0], r[1], r[2]),
                                               luminanceLinear(u[0], u[1], u[2]),
                                               luminanceLinear(d[0], d[1], d[2])});
                const float localContrast = clampf((maxLum - minLum) * 3.5f, 0.0f, 1.0f);
                const float edgeGate = localContrast * (1.0f - std::max(0.0f, maxLum - 0.85f) * 4.0f);
                const float k = amt * clampf(edgeGate, 0.0f, 1.0f);

                float* dst = img.pixel(x, y);
                for (int ch = 0; ch < 3; ++ch) {
                    const float blur = (l[ch] + r[ch] + u[ch] + d[ch]) * 0.25f;
                    const float high = c[ch] - blur;
                    dst[ch] = clampf(c[ch] + high * k, 0.0f, 1.0f);
                }
            }
        }
    });
}

} // namespace a52s_isp
