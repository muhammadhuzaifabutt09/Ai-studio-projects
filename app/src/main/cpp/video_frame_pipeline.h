#pragma once

#include "engine_core.h"

namespace a52s_isp {

// Offline real-time video frame processor supporting 4K60 temporal denoise,
// HDR10+ tone-curve rolloff, and DSLR color matching.
class VideoFramePipeline {
public:
    static void processFrameRgba(
        const uint32_t* curFrame,
        const uint32_t* prevFrame, // nullable for first frame / keyframes
        uint32_t* outFrame,
        int width,
        int height,
        const PipelineParams& params,
        ThreadPool& pool
    );
};

} // namespace a52s_isp
