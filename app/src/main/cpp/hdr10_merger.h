#pragma once

#include "engine_core.h"

namespace a52s_isp {

// Multi-frame HDR10+ exposure fusion with Mertens well-exposedness/contrast/saturation weights,
// motion ghost rejection, and SMPTE ST 2094-40 dynamic metadata generation (MaxCLL, MaxFALL, Bezier anchors).
class Hdr10Merger {
public:
    static ImageBufferF32 mergeExposureBurst(
        const std::vector<ImageBufferF32>& frames,
        float strength,
        Hdr10PlusMetadata& outMeta,
        ThreadPool& pool
    );

    // Synthesizes a 3-bracket virtual HDR10+ stack (-1.5EV, 0EV, +1.5EV) when processing a single frame
    static ImageBufferF32 fuseSingleFrameHdr10(
        const ImageBufferF32& base,
        float strength,
        Hdr10PlusMetadata& outMeta,
        ThreadPool& pool
    );

    static Hdr10PlusMetadata analyzeDynamicMetadata(
        const ImageBufferF32& hdrLinear,
        ThreadPool& pool
    );
};

} // namespace a52s_isp
