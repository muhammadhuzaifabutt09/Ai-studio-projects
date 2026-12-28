#pragma once

#include "engine_core.h"

namespace a52s_isp {

// Multi-threaded High-Resolution Upscaler (2x / 3x / 4x):
// - Catmull-Rom bicubic base reconstruction across all Snapdragon 778G cores
// - Edge-directed anti-ringing sharpening kernel to preserve diagonal micro-textures
class HighResUpscaler {
public:
    static ImageBufferF32 upscale(
        const ImageBufferF32& src,
        int factor,
        float sharpenStrength,
        ThreadPool& pool
    );

    static void applyAdaptiveSharpen(
        ImageBufferF32& img,
        float strength,
        ThreadPool& pool
    );
};

} // namespace a52s_isp
