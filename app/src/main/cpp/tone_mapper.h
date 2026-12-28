#pragma once

#include "engine_core.h"

namespace a52s_isp {

// Local Tone Mapping (LTM) via separable box-guided base/detail decomposition:
// - Shadow recovery & highlight compression in log-luminance domain
// - Micro-contrast / clarity enhancement on edge-preserving detail layer
// - ACES Filmic display rolloff tuned for DSLR-like dynamic range
class LocalToneMapper {
public:
    static void apply(
        ImageBufferF32& img,
        float shadowLift,
        float highlightRecovery,
        float microContrast,
        ThreadPool& pool
    );
};

} // namespace a52s_isp
