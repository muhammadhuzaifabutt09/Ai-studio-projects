package com.example.isp

import android.graphics.Bitmap

enum class ColorScienceProfile(
    val id: Int,
    val label: String,
    val subtitle: String,
    val defaultSat: Float,
    val defaultTemp: Float
) {
    DSLR_NATURAL(0, "DSLR Natural", "Balanced neutral optical curve", 1.04f, 0.0f),
    LEICA_M(1, "Leica M", "Rich micro-contrast, subtle warmth", 1.08f, 0.12f),
    KODAK_PORTRA(2, "Portra 400", "Creamy skin tones, lifted shadows", 1.02f, 0.24f),
    ZEISS_CINEMA(3, "Zeiss Cine", "Teal-orange cinema separation", 1.12f, -0.06f),
    FUJI_VELVIA(4, "Velvia Vivid", "Deep greens, punchy landscapes", 1.24f, 0.04f)
}

data class IspPipelineConfig(
    val enableHdr10Merge: Boolean = true,
    val enableMfnr: Boolean = true,
    val enableColorMatch: Boolean = true,
    val enableLocalToneMap: Boolean = true,
    val enableGpuShaderPass: Boolean = true,
    val enableDslrBokeh: Boolean = true,
    val enableNightEnhancer: Boolean = true,
    val enableUpscale: Boolean = true,
    val upscaleFactor: Int = 2,        // 1, 2, 4, or 8
    val hdrStrength: Float = 0.88f,
    val mfnrStrength: Float = 0.82f,
    val shadowLift: Float = 0.50f,
    val highlightRecovery: Float = 0.72f,
    val microContrast: Float = 0.48f,
    val colorMatchStrength: Float = 0.85f,
    val sharpenStrength: Float = 0.64f,
    val bokehStrength: Float = 0.42f,
    val dehazeStrength: Float = 0.35f,
    val nightBoost: Float = 0.25f,
    val saturation: Float = 1.10f,
    val temperatureShift: Float = 0.05f,
    val colorProfile: ColorScienceProfile = ColorScienceProfile.LEICA_M,
    val maxThreads: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(4)
) {
    companion object {
        fun maxedOut(upscaleFactor: Int = 4): IspPipelineConfig = IspPipelineConfig(
            enableHdr10Merge = true,
            enableMfnr = true,
            enableColorMatch = true,
            enableLocalToneMap = true,
            enableGpuShaderPass = true,
            enableDslrBokeh = true,
            enableNightEnhancer = true,
            enableUpscale = upscaleFactor > 1,
            upscaleFactor = upscaleFactor.coerceIn(1, 8),
            hdrStrength = 0.94f,
            mfnrStrength = 0.88f,
            shadowLift = 0.56f,
            highlightRecovery = 0.78f,
            microContrast = 0.52f,
            colorMatchStrength = 0.88f,
            sharpenStrength = 0.70f,
            bokehStrength = 0.48f,
            dehazeStrength = 0.42f,
            nightBoost = 0.28f,
            saturation = 1.12f,
            temperatureShift = 0.06f,
            colorProfile = ColorScienceProfile.LEICA_M,
            maxThreads = Runtime.getRuntime().availableProcessors().coerceAtLeast(4)
        )
    }
}

data class Hdr10MetadataReport(
    val maxCllNits: Float = 0f,
    val maxFallNits: Float = 0f,
    val kneePointX: Float = 0.72f,
    val kneePointY: Float = 0.80f
)

data class PipelineBenchmark(
    val backendName: String,
    val gpuAccelerated: Boolean,
    val neonEnabled: Boolean,
    val threadsUsed: Int,
    val hdrMs: Double,
    val mfnrMs: Double,
    val colorMs: Double,
    val ltmMs: Double,
    val bokehMs: Double,
    val nightEnhanceMs: Double = 0.0,
    val gpuShaderMs: Double,
    val upscaleMs: Double,
    val totalMs: Double,
    val inputWidth: Int,
    val inputHeight: Int,
    val outputWidth: Int,
    val outputHeight: Int,
    val estimatedSnrGainDb: Float,
    val hdrMeta: Hdr10MetadataReport,
    val sceneAnalysis: SceneAnalysisReport? = null
)

data class ProcessedFrameResult(
    val bitmap: Bitmap,
    val benchmark: PipelineBenchmark
)

enum class IspStage(val title: String) {
    IDLE("Ready"),
    ANALYZE("Analyzing Scene & Noise Floor"),
    NIGHT_ENHANCE("Hot-Pixel Kill & Dehaze"),
    MFNR("Multi-Frame Denoise (MFNR)"),
    HDR10("HDR10+ Exposure Fusion"),
    COLOR("CIELAB Color Matching"),
    LTM("Local Tone Mapping (ACES)"),
    BOKEH("DSLR Optical Bokeh"),
    GPU("OpenGL ES 3.x Shader Pass"),
    UPSCALE("Cascaded Super-Res Upscaler"),
    SAVING("Saving to Gallery"),
    DONE("Saved to Gallery")
}
