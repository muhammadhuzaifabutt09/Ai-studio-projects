#include "hdr10_merger.h"

namespace a52s_isp {

namespace {

inline float exposednessWeight(float luma) {
    // Gaussian centered around mid-gray (0.45 in perceptual space)
    const float perceptual = std::sqrt(clampf(luma, 0.0f, 1.0f));
    const float d = perceptual - 0.48f;
    return std::exp(-(d * d) / (2.0f * 0.22f * 0.22f));
}

inline float saturationWeight(float r, float g, float b) {
    const float mu = (r + g + b) * (1.0f / 3.0f);
    const float dr = r - mu, dg = g - mu, db = b - mu;
    return std::sqrt((dr * dr + dg * dg + db * db) * (1.0f / 3.0f)) + 1e-4f;
}

} // namespace

ImageBufferF32 Hdr10Merger::mergeExposureBurst(
    const std::vector<ImageBufferF32>& frames,
    float strength,
    Hdr10PlusMetadata& outMeta,
    ThreadPool& pool
) {
    if (frames.empty()) return {};
    if (frames.size() == 1) {
        return fuseSingleFrameHdr10(frames[0], strength, outMeta, pool);
    }

    const int w = frames[0].width;
    const int h = frames[0].height;
    const size_t refIdx = frames.size() / 2;
    const ImageBufferF32& ref = frames[refIdx];
    ImageBufferF32 out(w, h);
    const float blend = clampf(strength, 0.0f, 1.0f);

    pool.parallelFor(0, h, [&](int y0, int y1) {
        for (int y = y0; y < y1; ++y) {
            for (int x = 0; x < w; ++x) {
                const float* rp = ref.pixel(x, y);
                const float refLuma = luminanceLinear(rp[0], rp[1], rp[2]);

                float sumR = 0.0f, sumG = 0.0f, sumB = 0.0f, sumW = 0.0f;
                for (size_t f = 0; f < frames.size(); ++f) {
                    const float* p = frames[f].pixel(x, y);
                    const float luma = luminanceLinear(p[0], p[1], p[2]);

                    // Contrast weight via horizontal/vertical gradient
                    const int xl = std::max(0, x - 1), xr = std::min(w - 1, x + 1);
                    const int yu = std::max(0, y - 1), yd = std::min(h - 1, y + 1);
                    const float* pl = frames[f].pixel(xl, y);
                    const float* pr = frames[f].pixel(xr, y);
                    const float* pu = frames[f].pixel(x, yu);
                    const float* pd = frames[f].pixel(x, yd);
                    const float lap = std::fabs(
                        4.0f * luma - luminanceLinear(pl[0], pl[1], pl[2]) -
                        luminanceLinear(pr[0], pr[1], pr[2]) -
                        luminanceLinear(pu[0], pu[1], pu[2]) -
                        luminanceLinear(pd[0], pd[1], pd[2])
                    );

                    const float wExp = exposednessWeight(luma);
                    const float wSat = saturationWeight(p[0], p[1], p[2]);
                    const float wCon = lap + 0.05f;

                    // Ghost rejection relative to anchor exposure frame
                    float ghostWeight = 1.0f;
                    if (f != refIdx) {
                        const float diff = std::fabs(std::sqrt(clampf(luma, 0.0f, 1.0f)) -
                                                     std::sqrt(clampf(refLuma, 0.0f, 1.0f)));
                        ghostWeight = std::exp(-(diff * diff) / (2.0f * 0.16f * 0.16f));
                    }

                    const float wt = (wExp * std::pow(wSat, 0.45f) * std::pow(wCon, 0.35f) * ghostWeight) + 1e-5f;
                    sumR += p[0] * wt;
                    sumG += p[1] * wt;
                    sumB += p[2] * wt;
                    sumW += wt;
                }

                float* dst = out.pixel(x, y);
                const float invW = 1.0f / sumW;
                const float fr = sumR * invW;
                const float fg = sumG * invW;
                const float fb = sumB * invW;
                dst[0] = rp[0] + (fr - rp[0]) * blend;
                dst[1] = rp[1] + (fg - rp[1]) * blend;
                dst[2] = rp[2] + (fb - rp[2]) * blend;
            }
        }
    });

    outMeta = analyzeDynamicMetadata(out, pool);
    return out;
}

ImageBufferF32 Hdr10Merger::fuseSingleFrameHdr10(
    const ImageBufferF32& base,
    float strength,
    Hdr10PlusMetadata& outMeta,
    ThreadPool& pool
) {
    const int w = base.width;
    const int h = base.height;
    ImageBufferF32 out(w, h);
    const float evLow = std::pow(2.0f, -1.35f * strength);
    const float evHigh = std::pow(2.0f, 1.35f * strength);

    pool.parallelFor(0, h, [&](int y0, int y1) {
        for (int y = y0; y < y1; ++y) {
            for (int x = 0; x < w; ++x) {
                const float* p = base.pixel(x, y);
                const float underR = clampf(p[0] * evLow, 0.0f, 1.0f);
                const float underG = clampf(p[1] * evLow, 0.0f, 1.0f);
                const float underB = clampf(p[2] * evLow, 0.0f, 1.0f);

                const float overR = clampf(p[0] * evHigh, 0.0f, 1.0f);
                const float overG = clampf(p[1] * evHigh, 0.0f, 1.0f);
                const float overB = clampf(p[2] * evHigh, 0.0f, 1.0f);

                const float wUnder = exposednessWeight(luminanceLinear(underR, underG, underB));
                const float wBase = exposednessWeight(luminanceLinear(p[0], p[1], p[2])) * 1.15f;
                const float wOver = exposednessWeight(luminanceLinear(overR, overG, overB));
                const float invW = 1.0f / (wUnder + wBase + wOver + 1e-5f);

                float* dst = out.pixel(x, y);
                dst[0] = (underR * wUnder + p[0] * wBase + overR * wOver) * invW;
                dst[1] = (underG * wUnder + p[1] * wBase + overG * wOver) * invW;
                dst[2] = (underB * wUnder + p[2] * wBase + overB * wOver) * invW;
            }
        }
    });

    outMeta = analyzeDynamicMetadata(out, pool);
    return out;
}

Hdr10PlusMetadata Hdr10Merger::analyzeDynamicMetadata(const ImageBufferF32& hdrLinear, ThreadPool& pool) {
    constexpr int kBins = 256;
    std::vector<int64_t> hist(kBins, 0);
    std::mutex histMutex;
    float globalMax = 0.0f;
    double globalSum = 0.0;
    const int64_t totalPixels = static_cast<int64_t>(hdrLinear.width) * hdrLinear.height;

    pool.parallelFor(0, hdrLinear.height, [&](int y0, int y1) {
        int64_t localHist[kBins] = {0};
        float localMax = 0.0f;
        double localSum = 0.0;
        for (int y = y0; y < y1; ++y) {
            const float* row = hdrLinear.pixel(0, y);
            for (int x = 0; x < hdrLinear.width; ++x) {
                const float yVal = clampf(luminanceLinear(row[x * 3], row[x * 3 + 1], row[x * 3 + 2]), 0.0f, 1.0f);
                const int bin = std::min(kBins - 1, static_cast<int>(std::sqrt(yVal) * (kBins - 1)));
                localHist[bin]++;
                if (yVal > localMax) localMax = yVal;
                localSum += yVal;
            }
        }
        std::lock_guard<std::mutex> lock(histMutex);
        for (int i = 0; i < kBins; ++i) hist[i] += localHist[i];
        if (localMax > globalMax) globalMax = localMax;
        globalSum += localSum;
    });

    Hdr10PlusMetadata meta;
    // Scale normalized linear scene luminance into 1000-nit ST 2084 mastering target
    meta.maxCllNits = clampf(globalMax * 1000.0f, 120.0f, 1200.0f);
    meta.maxFallNits = clampf(static_cast<float>((globalSum / std::max<int64_t>(1, totalPixels)) * 1000.0f), 40.0f, 600.0f);

    // 75th percentile determines ST 2094-40 knee point anchor
    int64_t accum = 0;
    float p75 = 0.72f;
    const int64_t target75 = (totalPixels * 75) / 100;
    for (int i = 0; i < kBins; ++i) {
        accum += hist[i];
        if (accum >= target75) {
            p75 = static_cast<float>(i) / static_cast<float>(kBins - 1);
            break;
        }
    }
    meta.kneePointX = clampf(p75, 0.35f, 0.90f);
    meta.kneePointY = clampf(p75 * 1.08f, 0.45f, 0.95f);
    for (int i = 0; i < 9; ++i) {
        const float t = (i + 1) / 10.0f;
        meta.bezierAnchors[i] = clampf(std::pow(t, 0.88f) * meta.kneePointY + (1.0f - meta.kneePointY) * t, 0.0f, 1.0f);
    }
    return meta;
}

} // namespace a52s_isp
