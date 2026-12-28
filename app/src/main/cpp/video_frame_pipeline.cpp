#include "video_frame_pipeline.h"
#include "color_matcher.h"
#include "tone_mapper.h"
#include "upscaler.h"

namespace a52s_isp {

void VideoFramePipeline::processFrameRgba(
    const uint32_t* curFrame,
    const uint32_t* prevFrame,
    uint32_t* outFrame,
    int width,
    int height,
    const PipelineParams& params,
    ThreadPool& pool
) {
    ImageBufferF32 cur = rgba8ToLinearF32(curFrame, width, height, pool);

    // Lightweight motion-adaptive temporal blend for 4K60 video MFNR
    if (params.enableMfnr && prevFrame != nullptr && params.mfnrStrength > 0.02f) {
        ImageBufferF32 prev = rgba8ToLinearF32(prevFrame, width, height, pool);
        const float sigma = 0.045f;
        const float invTwoSigma2 = 1.0f / (2.0f * sigma * sigma);
        const float alpha = clampf(params.mfnrStrength * 0.55f, 0.0f, 0.55f);

        pool.parallelFor(0, height, [&](int y0, int y1) {
            for (int y = y0; y < y1; ++y) {
                for (int x = 0; x < width; ++x) {
                    float* cp = cur.pixel(x, y);
                    const float* pp = prev.pixel(x, y);
                    const float dr = cp[0] - pp[0];
                    const float dg = cp[1] - pp[1];
                    const float db = cp[2] - pp[2];
                    const float diff2 = (dr * dr + dg * dg + db * db) * (1.0f / 3.0f);
                    const float w = alpha * std::exp(-diff2 * invTwoSigma2);
                    cp[0] = cp[0] * (1.0f - w) + pp[0] * w;
                    cp[1] = cp[1] * (1.0f - w) + pp[1] * w;
                    cp[2] = cp[2] * (1.0f - w) + pp[2] * w;
                }
            }
        });
    }

    if (params.enableColorMatch) {
        ColorMatcher::applyAutoColorMatch(
            cur,
            params.colorProfileId,
            params.colorMatchStrength,
            params.temperatureShift,
            params.saturation,
            pool
        );
    }

    if (params.enableLocalToneMap) {
        LocalToneMapper::apply(
            cur,
            params.shadowLift,
            params.highlightRecovery,
            params.microContrast,
            pool
        );
    }

    if (params.sharpenStrength > 0.02f) {
        HighResUpscaler::applyAdaptiveSharpen(cur, params.sharpenStrength, pool);
    }

    linearF32ToRgba8(cur, outFrame, pool);
}

} // namespace a52s_isp
