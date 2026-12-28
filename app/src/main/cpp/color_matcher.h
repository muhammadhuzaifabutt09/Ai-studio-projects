#pragma once

#include "engine_core.h"

namespace a52s_isp {

// Automated Color Matching & Illuminant Calibration:
// - Shades-of-Gray auto white balance (Minkowski p=6 norm)
// - CIELAB (L*a*b*) Reinhard statistical mean/std color transfer from reference stats or profile
// - DSLR film/optics color science LUT matrix
class ColorMatcher {
public:
    static void applyAutoColorMatch(
        ImageBufferF32& img,
        int profileId,
        float strength,
        float temperatureShift,
        float saturation,
        ThreadPool& pool
    );

    static void transferFromReference(
        ImageBufferF32& target,
        const ImageBufferF32& reference,
        float strength,
        ThreadPool& pool
    );
};

} // namespace a52s_isp
