#include "mfnr_processor.h"

namespace a52s_isp {

namespace {

// Search ±searchRadius pixels for best matching 8x8 luminance block using SAD
void findTileOffset(
    const ImageBufferF32& ref,
    const ImageBufferF32& alt,
    int tx,
    int ty,
    int tileSize,
    int searchRadius,
    int& bestDx,
    int& bestDy,
    float& bestSad
) {
    bestDx = 0;
    bestDy = 0;
    bestSad = 1e9f;
    const int w = ref.width;
    const int h = ref.height;

    for (int dy = -searchRadius; dy <= searchRadius; dy += 2) {
        for (int dx = -searchRadius; dx <= searchRadius; dx += 2) {
            float sad = 0.0f;
            int samples = 0;
            for (int y = 0; y < tileSize; y += 2) {
                const int ry = ty + y;
                const int ay = ry + dy;
                if (ry < 0 || ry >= h || ay < 0 || ay >= h) continue;
                for (int x = 0; x < tileSize; x += 2) {
                    const int rx = tx + x;
                    const int ax = rx + dx;
                    if (rx < 0 || rx >= w || ax < 0 || ax >= w) continue;
                    const float* rp = ref.pixel(rx, ry);
                    const float* ap = alt.pixel(ax, ay);
                    const float rl = luminanceLinear(rp[0], rp[1], rp[2]);
                    const float al = luminanceLinear(ap[0], ap[1], ap[2]);
                    sad += std::fabs(rl - al);
                    samples++;
                }
            }
            if (samples > 0) {
                sad /= static_cast<float>(samples);
                if (sad < bestSad) {
                    bestSad = sad;
                    bestDx = dx;
                    bestDy = dy;
                }
            }
        }
    }
}

} // namespace

ImageBufferF32 MfnrProcessor::temporalMerge(
    const std::vector<ImageBufferF32>& burst,
    float strength,
    float& outEstimatedSnrGainDb,
    ThreadPool& pool
) {
    if (burst.empty()) {
        outEstimatedSnrGainDb = 0.0f;
        return {};
    }
    const float clamped = clampf(strength, 0.0f, 1.0f);
    if (burst.size() == 1) {
        outEstimatedSnrGainDb = 3.2f * clamped;
        return spatialBilateralDenoise(burst[0], clamped, pool);
    }

    const int w = burst[0].width;
    const int h = burst[0].height;
    const ImageBufferF32& ref = burst[0];
    ImageBufferF32 merged = ref;

    constexpr int kTile = 16;
    constexpr int kSearch = 6;
    const float motionSigma = 0.045f + (1.0f - clamped) * 0.02f;

    const int tilesY = (h + kTile - 1) / kTile;
    const int tilesX = (w + kTile - 1) / kTile;

    pool.parallelFor(0, tilesY, [&](int ty0, int ty1) {
        for (int tiy = ty0; tiy < ty1; ++tiy) {
            const int ty = tiy * kTile;
            for (int tix = 0; tix < tilesX; ++tix) {
                const int tx = tix * kTile;
                const int yEnd = std::min(h, ty + kTile);
                const int xEnd = std::min(w, tx + kTile);

                std::vector<std::pair<int, int>> offsets(burst.size(), {0, 0});
                for (size_t f = 1; f < burst.size(); ++f) {
                    int dx = 0, dy = 0;
                    float sad = 0.0f;
                    findTileOffset(ref, burst[f], tx, ty, kTile, kSearch, dx, dy, sad);
                    offsets[f] = {dx, dy};
                }

                for (int y = ty; y < yEnd; ++y) {
                    for (int x = tx; x < xEnd; ++x) {
                        const float* rp = ref.pixel(x, y);
                        float accR = rp[0], accG = rp[1], accB = rp[2], accW = 1.0f;

                        for (size_t f = 1; f < burst.size(); ++f) {
                            const int ax = std::max(0, std::min(w - 1, x + offsets[f].first));
                            const int ay = std::max(0, std::min(h - 1, y + offsets[f].second));
                            const float* ap = burst[f].pixel(ax, ay);
                            const float dr = ap[0] - rp[0];
                            const float dg = ap[1] - rp[1];
                            const float db = ap[2] - rp[2];
                            const float dist2 = (dr * dr + dg * dg + db * db) * (1.0f / 3.0f);
                            const float wt = std::exp(-dist2 / (2.0f * motionSigma * motionSigma)) * clamped;
                            accR += ap[0] * wt;
                            accG += ap[1] * wt;
                            accB += ap[2] * wt;
                            accW += wt;
                        }

                        float* dst = merged.pixel(x, y);
                        const float invW = 1.0f / accW;
                        dst[0] = accR * invW;
                        dst[1] = accG * invW;
                        dst[2] = accB * invW;
                    }
                }
            }
        }
    });

    outEstimatedSnrGainDb = 10.0f * std::log10(static_cast<float>(burst.size())) * clamped + 1.8f * clamped;
    return spatialBilateralDenoise(merged, clamped * 0.65f, pool);
}

ImageBufferF32 MfnrProcessor::spatialBilateralDenoise(
    const ImageBufferF32& src,
    float strength,
    ThreadPool& pool
) {
    const int w = src.width;
    const int h = src.height;
    ImageBufferF32 out(w, h);
    const float s = clampf(strength, 0.0f, 1.0f);
    if (s <= 0.02f) {
        return src;
    }

    const int radius = s > 0.55f ? 3 : 2;
    const float sigmaS = 1.6f + s * 1.4f;
    const float invTwoSigmaS2 = 1.0f / (2.0f * sigmaS * sigmaS);
    const float sigmaLuma = 0.032f + s * 0.045f;
    const float sigmaChroma = 0.065f + s * 0.09f; // Stronger chroma suppression mimics flagship ISP
    const float invTwoSigmaL2 = 1.0f / (2.0f * sigmaLuma * sigmaLuma);
    const float invTwoSigmaC2 = 1.0f / (2.0f * sigmaChroma * sigmaChroma);

    pool.parallelFor(0, h, [&](int y0, int y1) {
        for (int y = y0; y < y1; ++y) {
            for (int x = 0; x < w; ++x) {
                const float* cp = src.pixel(x, y);
                const float cy = luminanceLinear(cp[0], cp[1], cp[2]);
                const float cu = cp[2] - cy;
                const float cv = cp[0] - cy;

                float sumY = 0.0f, sumU = 0.0f, sumV = 0.0f;
                float sumWY = 0.0f, sumWC = 0.0f;

                for (int dy = -radius; dy <= radius; ++dy) {
                    const int ny = std::max(0, std::min(h - 1, y + dy));
                    for (int dx = -radius; dx <= radius; ++dx) {
                        const int nx = std::max(0, std::min(w - 1, x + dx));
                        const float* np = src.pixel(nx, ny);
                        const float nyL = luminanceLinear(np[0], np[1], np[2]);
                        const float nu = np[2] - nyL;
                        const float nv = np[0] - nyL;

                        const float ws = std::exp(-(dx * dx + dy * dy) * invTwoSigmaS2);
                        const float dl = nyL - cy;
                        const float wy = ws * std::exp(-(dl * dl) * invTwoSigmaL2);
                        const float dc = (nu - cu) * (nu - cu) + (nv - cv) * (nv - cv);
                        const float wc = ws * std::exp(-dc * invTwoSigmaC2);

                        sumY += nyL * wy;
                        sumWY += wy;
                        sumU += nu * wc;
                        sumV += nv * wc;
                        sumWC += wc;
                    }
                }

                const float fy = sumY / (sumWY + 1e-6f);
                const float fu = sumU / (sumWC + 1e-6f);
                const float fv = sumV / (sumWC + 1e-6f);

                // Reconstruct BT.2020 YUV back to linear RGB
                const float r = fv + fy;
                const float b = fu + fy;
                const float g = (fy - 0.2627f * r - 0.0593f * b) / 0.6780f;

                float* dst = out.pixel(x, y);
                dst[0] = clampf(r, 0.0f, 1.0f);
                dst[1] = clampf(g, 0.0f, 1.0f);
                dst[2] = clampf(b, 0.0f, 1.0f);
            }
        }
    });

    return out;
}

} // namespace a52s_isp
