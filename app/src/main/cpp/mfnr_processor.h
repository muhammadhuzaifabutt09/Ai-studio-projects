#pragma once

#include "engine_core.h"

namespace a52s_isp {

// Multi-Frame Noise Reduction (MFNR):
// 1. Tile-based block matching alignment using SAD luminance error
// 2. Robust temporal Huber merging with motion rejection
// 3. Variance-aware spatial edge-preserving chroma + luma bilateral denoising
class MfnrProcessor {
public:
    static ImageBufferF32 temporalMerge(
        const std::vector<ImageBufferF32>& burst,
        float strength,
        float& outEstimatedSnrGainDb,
        ThreadPool& pool
    );

    static ImageBufferF32 spatialBilateralDenoise(
        const ImageBufferF32& src,
        float strength,
        ThreadPool& pool
    );
};

} // namespace a52s_isp
