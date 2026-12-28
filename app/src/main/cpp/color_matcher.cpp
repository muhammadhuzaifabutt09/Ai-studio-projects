#include "color_matcher.h"

namespace a52s_isp {

namespace {

struct LabStats {
    float meanL = 50.0f, meanA = 0.0f, meanB = 0.0f;
    float stdL = 20.0f, stdA = 10.0f, stdB = 10.0f;
};

// Linear RGB -> CIE XYZ (D65) -> CIELAB
inline void linearRgbToLab(float r, float g, float b, float& L, float& a, float& bb) {
    const float x = (0.4124564f * r + 0.3575761f * g + 0.1804375f * b) / 0.95047f;
    const float y = (0.2126729f * r + 0.7151522f * g + 0.0721750f * b);
    const float z = (0.0193339f * r + 0.1191920f * g + 0.9503041f * b) / 1.08883f;

    auto f = [](float t) {
        return (t > 0.008856f) ? std::cbrt(t) : (7.787f * t + 16.0f / 116.0f);
    };
    const float fx = f(x), fy = f(y), fz = f(z);
    L = 116.0f * fy - 16.0f;
    a = 500.0f * (fx - fy);
    bb = 200.0f * (fy - fz);
}

inline void labToLinearRgb(float L, float a, float bb, float& r, float& g, float& b) {
    const float fy = (L + 16.0f) / 116.0f;
    const float fx = a / 500.0f + fy;
    const float fz = fy - bb / 200.0f;

    auto finv = [](float t) {
        const float t3 = t * t * t;
        return (t3 > 0.008856f) ? t3 : ((t - 16.0f / 116.0f) / 7.787f);
    };
    const float x = finv(fx) * 0.95047f;
    const float y = finv(fy);
    const float z = finv(fz) * 1.08883f;

    r = clampf(3.2404542f * x - 1.5371385f * y - 0.4985314f * z, 0.0f, 1.0f);
    g = clampf(-0.9692660f * x + 1.8760108f * y + 0.0415560f * z, 0.0f, 1.0f);
    b = clampf(0.0556434f * x - 0.2040259f * y + 1.0572252f * z, 0.0f, 1.0f);
}

LabStats computeLabStats(const ImageBufferF32& img, ThreadPool& pool) {
    const int step = std::max(1, std::min(img.width, img.height) / 160);
    double sumL = 0, sumA = 0, sumB = 0;
    double sqL = 0, sqA = 0, sqB = 0;
    int64_t count = 0;
    std::mutex mtx;

    pool.parallelFor(0, img.height, [&](int y0, int y1) {
        double lL = 0, lA = 0, lB = 0, lsL = 0, lsA = 0, lsB = 0;
        int64_t lc = 0;
        for (int y = y0; y < y1; y += step) {
            for (int x = 0; x < img.width; x += step) {
                const float* p = img.pixel(x, y);
                float L, a, bb;
                linearRgbToLab(p[0], p[1], p[2], L, a, bb);
                lL += L; lA += a; lB += bb;
                lsL += L * L; lsA += a * a; lsB += bb * bb;
                lc++;
            }
        }
        std::lock_guard<std::mutex> lock(mtx);
        sumL += lL; sumA += lA; sumB += lB;
        sqL += lsL; sqA += lsA; sqB += lsB;
        count += lc;
    });

    LabStats s;
    if (count <= 0) return s;
    const double n = static_cast<double>(count);
    s.meanL = static_cast<float>(sumL / n);
    s.meanA = static_cast<float>(sumA / n);
    s.meanB = static_cast<float>(sumB / n);
    s.stdL = static_cast<float>(std::sqrt(std::max(1.0, sqL / n - s.meanL * s.meanL)));
    s.stdA = static_cast<float>(std::sqrt(std::max(1.0, sqA / n - s.meanA * s.meanA)));
    s.stdB = static_cast<float>(std::sqrt(std::max(1.0, sqB / n - s.meanB * s.meanB)));
    return s;
}

LabStats getTargetProfileStats(int profileId) {
    // Carefully calibrated target CIELAB statistics inspired by optical DSLR profiles
    switch (profileId) {
        case 1: // Leica M Natural (rich contrast, subtle warm neutral)
            return {50.0f, 1.4f, 3.2f, 27.5f, 11.5f, 13.0f};
        case 2: // Kodak Portra 400 (creamy golden skin tones, lifted shadows)
            return {56.0f, 3.2f, 8.8f, 23.0f, 10.5f, 12.5f};
        case 3: // Zeiss Cinema Teal-Orange (cinematic separation)
            return {48.0f, -1.8f, 2.2f, 28.0f, 14.0f, 16.5f};
        case 4: // Fuji Velvia Vivid (punchy landscapes & emerald greens)
            return {51.5f, -2.5f, 4.5f, 29.0f, 16.5f, 18.0f};
        default: // DSLR Natural Reference
            return {52.0f, 0.5f, 1.8f, 25.5f, 12.0f, 13.5f};
    }
}

} // namespace

void ColorMatcher::applyAutoColorMatch(
    ImageBufferF32& img,
    int profileId,
    float strength,
    float temperatureShift,
    float saturation,
    ThreadPool& pool
) {
    const float blend = clampf(strength, 0.0f, 1.0f);
    // 1. Shades-of-Gray (Minkowski p=6) auto white balance estimate
    double sumR = 0.0, sumG = 0.0, sumB = 0.0;
    const int step = std::max(1, std::min(img.width, img.height) / 140);
    std::mutex wbMutex;
    pool.parallelFor(0, img.height, [&](int y0, int y1) {
        double lr = 0.0, lg = 0.0, lb = 0.0;
        for (int y = y0; y < y1; y += step) {
            for (int x = 0; x < img.width; x += step) {
                const float* p = img.pixel(x, y);
                const float r = clampf(p[0], 0.001f, 0.99f);
                const float g = clampf(p[1], 0.001f, 0.99f);
                const float b = clampf(p[2], 0.001f, 0.99f);
                lr += std::pow(r, 6.0);
                lg += std::pow(g, 6.0);
                lb += std::pow(b, 6.0);
            }
        }
        std::lock_guard<std::mutex> lock(wbMutex);
        sumR += lr; sumG += lg; sumB += lb;
    });

    const float estR = static_cast<float>(std::pow(std::max(1e-9, sumR), 1.0 / 6.0));
    const float estG = static_cast<float>(std::pow(std::max(1e-9, sumG), 1.0 / 6.0));
    const float estB = static_cast<float>(std::pow(std::max(1e-9, sumB), 1.0 / 6.0));
    const float avg = (estR + estG + estB) / 3.0f;

    const float wbR = clampf(avg / std::max(1e-4f, estR), 0.80f, 1.25f) * (1.0f + temperatureShift * 0.18f);
    const float wbG = clampf(avg / std::max(1e-4f, estG), 0.85f, 1.18f);
    const float wbB = clampf(avg / std::max(1e-4f, estB), 0.80f, 1.25f) * (1.0f - temperatureShift * 0.18f);

    const float gR = 1.0f + (wbR - 1.0f) * (0.55f * blend);
    const float gG = 1.0f + (wbG - 1.0f) * (0.55f * blend);
    const float gB = 1.0f + (wbB - 1.0f) * (0.55f * blend);

    // 2. Apply WB gains then compute CIELAB statistics for Reinhard profile matching
    pool.parallelFor(0, img.height, [&](int y0, int y1) {
        for (int y = y0; y < y1; ++y) {
            float* row = img.pixel(0, y);
            for (int x = 0; x < img.width; ++x) {
                row[x * 3 + 0] = clampf(row[x * 3 + 0] * gR, 0.0f, 1.0f);
                row[x * 3 + 1] = clampf(row[x * 3 + 1] * gG, 0.0f, 1.0f);
                row[x * 3 + 2] = clampf(row[x * 3 + 2] * gB, 0.0f, 1.0f);
            }
        }
    });

    const LabStats src = computeLabStats(img, pool);
    const LabStats dst = getTargetProfileStats(profileId);
    const float labBlend = 0.35f * blend;
    const float scaleL = clampf(dst.stdL / std::max(4.0f, src.stdL), 0.78f, 1.28f);
    const float scaleA = clampf(dst.stdA / std::max(4.0f, src.stdA), 0.78f, 1.28f);
    const float scaleB = clampf(dst.stdB / std::max(4.0f, src.stdB), 0.78f, 1.28f);

    pool.parallelFor(0, img.height, [&](int y0, int y1) {
        for (int y = y0; y < y1; ++y) {
            for (int x = 0; x < img.width; ++x) {
                float* p = img.pixel(x, y);
                float L, a, bb;
                linearRgbToLab(p[0], p[1], p[2], L, a, bb);
                const float tL = (L - src.meanL) * scaleL + dst.meanL;
                const float tA = (a - src.meanA) * scaleA + dst.meanA;
                const float tB = (bb - src.meanB) * scaleB + dst.meanB;

                const float mL = L + (tL - L) * labBlend;
                const float mA = (a + (tA - a) * labBlend) * saturation;
                const float mB = (bb + (tB - bb) * labBlend) * saturation;

                labToLinearRgb(clampf(mL, 0.0f, 100.0f), clampf(mA, -110.0f, 110.0f), clampf(mB, -110.0f, 110.0f), p[0], p[1], p[2]);
            }
        }
    });
}

void ColorMatcher::transferFromReference(
    ImageBufferF32& target,
    const ImageBufferF32& reference,
    float strength,
    ThreadPool& pool
) {
    const float blend = clampf(strength, 0.0f, 1.0f);
    const LabStats src = computeLabStats(target, pool);
    const LabStats ref = computeLabStats(reference, pool);
    const float sL = clampf(ref.stdL / std::max(4.0f, src.stdL), 0.7f, 1.4f);
    const float sA = clampf(ref.stdA / std::max(4.0f, src.stdA), 0.7f, 1.4f);
    const float sB = clampf(ref.stdB / std::max(4.0f, src.stdB), 0.7f, 1.4f);

    pool.parallelFor(0, target.height, [&](int y0, int y1) {
        for (int y = y0; y < y1; ++y) {
            for (int x = 0; x < target.width; ++x) {
                float* p = target.pixel(x, y);
                float L, a, bb;
                linearRgbToLab(p[0], p[1], p[2], L, a, bb);
                const float tL = (L - src.meanL) * sL + ref.meanL;
                const float tA = (a - src.meanA) * sA + ref.meanA;
                const float tB = (bb - src.meanB) * sB + ref.meanB;
                labToLinearRgb(
                    clampf(L + (tL - L) * blend, 0.0f, 100.0f),
                    clampf(a + (tA - a) * blend, -110.0f, 110.0f),
                    clampf(bb + (tB - bb) * blend, -110.0f, 110.0f),
                    p[0], p[1], p[2]
                );
            }
        }
    });
}

} // namespace a52s_isp
