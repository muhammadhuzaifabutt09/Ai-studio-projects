package com.example.isp

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class DetectedSceneType(val label: String) {
    NIGHT_LOW_LIGHT("Night / Low Light"),
    HIGH_CONTRAST_HDR("High-Contrast HDR"),
    PORTRAIT_WARM("Portrait / Warm Tone"),
    LANDSCAPE_VIVID("Landscape / Wide"),
    MACRO_DETAIL("High-Detail Macro"),
    DAYLIGHT_BALANCED("Daylight Balanced")
}

data class SceneAnalysisReport(
    val sceneType: DetectedSceneType,
    val avgLuminance: Float,
    val dynamicRangeStops: Float,
    val shadowClipPct: Float,
    val highlightClipPct: Float,
    val estimatedNoiseLevel: Float,
    val edgeSharpnessScore: Float,
    val wbBiasDescription: String,
    val autoSummary: String
)

/**
 * 100% offline deterministic computer-vision scene analyzer.
 * Computes luminance histograms, Laplacian noise variance, clipping percentages,
 * edge sharpness, and color cast to automatically tune the entire ISP pipeline with zero manual effort.
 */
object SceneAnalyzer {

    fun analyze(bitmap: Bitmap): SceneAnalysisReport {
        val w = bitmap.width
        val h = bitmap.height
        val step = max(1, min(w, h) / 140)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var sumLum = 0.0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var shadowClip = 0
        var highClip = 0
        var count = 0
        var minL = 1f
        var maxL = 0f

        var noiseAcc = 0.0
        var edgeAcc = 0.0
        var gradCount = 0

        for (y in step until (h - step) step step) {
            val row = y * w
            val rowUp = (y - step) * w
            val rowDn = (y + step) * w
            for (x in step until (w - step) step step) {
                val c = pixels[row + x]
                val r = ((c shr 16) and 0xFF) / 255f
                val g = ((c shr 8) and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                val lum = 0.2627f * r + 0.6780f * g + 0.0593f * b

                sumLum += lum
                sumR += r
                sumG += g
                sumB += b
                if (lum < 0.06f) shadowClip++
                if (lum > 0.94f) highClip++
                if (lum < minL) minL = lum
                if (lum > maxL) maxL = lum
                count++

                // Fast Laplacian response estimates both noise floor & edge sharpness
                val lC = pixels[row + x - step]
                val rC = pixels[row + x + step]
                val uC = pixels[rowUp + x]
                val dC = pixels[rowDn + x]
                val lumL = (((lC shr 16) and 0xFF) * 0.26f + ((lC shr 8) and 0xFF) * 0.68f + (lC and 0xFF) * 0.06f) / 255f
                val lumR = (((rC shr 16) and 0xFF) * 0.26f + ((rC shr 8) and 0xFF) * 0.68f + (rC and 0xFF) * 0.06f) / 255f
                val lumU = (((uC shr 16) and 0xFF) * 0.26f + ((uC shr 8) and 0xFF) * 0.68f + (uC and 0xFF) * 0.06f) / 255f
                val lumD = (((dC shr 16) and 0xFF) * 0.26f + ((dC shr 8) and 0xFF) * 0.68f + (dC and 0xFF) * 0.06f) / 255f

                val lap = abs(4f * lum - lumL - lumR - lumU - lumD)
                if (lap < 0.14f) noiseAcc += lap else edgeAcc += lap
                gradCount++
            }
        }

        val n = max(1, count).toFloat()
        val avgLum = (sumLum / n).toFloat()
        val avgR = (sumR / n).toFloat()
        val avgG = (sumG / n).toFloat()
        val avgB = (sumB / n).toFloat()
        val shadowPct = (shadowClip / n) * 100f
        val highPct = (highClip / n) * 100f
        val noiseLevel = if (gradCount > 0) ((noiseAcc / gradCount) * 8.0).toFloat().coerceIn(0f, 1f) else 0.15f
        val sharpScore = if (gradCount > 0) ((edgeAcc / gradCount) * 2.5).toFloat().coerceIn(0f, 1f) else 0.5f
        val drStops = sqrt((maxL - minL).coerceAtLeast(0.05f)) * 12.2f

        val rbRatio = avgR / max(0.01f, avgB)
        val wbDesc = when {
            rbRatio > 1.18f -> "Warm cast detected"
            rbRatio < 0.85f -> "Cool tint detected"
            else -> "Neutral balance"
        }

        val greenDominance = avgG / max(0.01f, (avgR + avgB) * 0.5f)
        val sceneType = when {
            avgLum < 0.28f || (shadowPct > 32f && noiseLevel > 0.22f) -> DetectedSceneType.NIGHT_LOW_LIGHT
            shadowPct > 14f && highPct > 8f -> DetectedSceneType.HIGH_CONTRAST_HDR
            greenDominance > 1.08f && avgLum > 0.34f -> DetectedSceneType.LANDSCAPE_VIVID
            sharpScore > 0.52f && avgLum > 0.32f -> DetectedSceneType.MACRO_DETAIL
            rbRatio > 1.08f && avgLum in 0.32f..0.72f -> DetectedSceneType.PORTRAIT_WARM
            else -> DetectedSceneType.DAYLIGHT_BALANCED
        }

        val summary = when (sceneType) {
            DetectedSceneType.NIGHT_LOW_LIGHT -> "Max MFNR denoise + deep shadow lift + warm highlight protection"
            DetectedSceneType.HIGH_CONTRAST_HDR -> "Heavy HDR10+ exposure fusion + highlight rolloff + shadow recovery"
            DetectedSceneType.PORTRAIT_WARM -> "Kodak Portra skin curve + DSLR optical bokeh + clean chroma"
            DetectedSceneType.LANDSCAPE_VIVID -> "Velvia color match + crisp micro-contrast + sky highlight clamp"
            DetectedSceneType.MACRO_DETAIL -> "Maximum CAS edge sharpening + local texture boost + shallow bokeh"
            DetectedSceneType.DAYLIGHT_BALANCED -> "Leica M natural optics + balanced HDR10+ + adaptive sharpening"
        }

        return SceneAnalysisReport(
            sceneType = sceneType,
            avgLuminance = avgLum,
            dynamicRangeStops = drStops,
            shadowClipPct = shadowPct,
            highlightClipPct = highPct,
            estimatedNoiseLevel = noiseLevel,
            edgeSharpnessScore = sharpScore,
            wbBiasDescription = wbDesc,
            autoSummary = summary
        )
    }

    /**
     * Generates a maxed-out, scene-adaptive IspPipelineConfig so the user never has to tweak sliders manually.
     */
    fun buildAutoMaxedConfig(
        analysis: SceneAnalysisReport,
        preferredUpscale: Int,
        forceBokeh: Boolean = true,
        cpuCores: Int = Runtime.getRuntime().availableProcessors()
    ): IspPipelineConfig {
        val maxThreads = cpuCores.coerceIn(4, 16)
        return when (analysis.sceneType) {
            DetectedSceneType.NIGHT_LOW_LIGHT -> IspPipelineConfig(
                enableHdr10Merge = true,
                enableMfnr = true,
                enableColorMatch = true,
                enableLocalToneMap = true,
                enableGpuShaderPass = true,
                enableDslrBokeh = forceBokeh,
                enableUpscale = preferredUpscale > 1,
                upscaleFactor = preferredUpscale,
                hdrStrength = 0.92f,
                mfnrStrength = 0.96f,
                shadowLift = 0.68f,
                highlightRecovery = 0.72f,
                microContrast = 0.36f,
                colorMatchStrength = 0.80f,
                sharpenStrength = 0.56f,
                bokehStrength = if (forceBokeh) 0.38f else 0f,
                saturation = 1.08f,
                temperatureShift = 0.06f,
                colorProfile = ColorScienceProfile.DSLR_NATURAL,
                maxThreads = maxThreads
            )
            DetectedSceneType.HIGH_CONTRAST_HDR -> IspPipelineConfig(
                enableHdr10Merge = true,
                enableMfnr = true,
                enableColorMatch = true,
                enableLocalToneMap = true,
                enableGpuShaderPass = true,
                enableDslrBokeh = forceBokeh,
                enableUpscale = preferredUpscale > 1,
                upscaleFactor = preferredUpscale,
                hdrStrength = 1.0f,
                mfnrStrength = (0.55f + analysis.estimatedNoiseLevel * 0.35f).coerceIn(0.5f, 0.95f),
                shadowLift = 0.62f,
                highlightRecovery = 0.88f,
                microContrast = 0.48f,
                colorMatchStrength = 0.85f,
                sharpenStrength = 0.64f,
                bokehStrength = if (forceBokeh) 0.35f else 0f,
                saturation = 1.12f,
                temperatureShift = 0.04f,
                colorProfile = ColorScienceProfile.LEICA_M,
                maxThreads = maxThreads
            )
            DetectedSceneType.PORTRAIT_WARM -> IspPipelineConfig(
                enableHdr10Merge = true,
                enableMfnr = true,
                enableColorMatch = true,
                enableLocalToneMap = true,
                enableGpuShaderPass = true,
                enableDslrBokeh = true,
                enableUpscale = preferredUpscale > 1,
                upscaleFactor = preferredUpscale,
                hdrStrength = 0.78f,
                mfnrStrength = 0.78f,
                shadowLift = 0.48f,
                highlightRecovery = 0.64f,
                microContrast = 0.32f,
                colorMatchStrength = 0.88f,
                sharpenStrength = 0.58f,
                bokehStrength = 0.62f,
                saturation = 1.05f,
                temperatureShift = 0.14f,
                colorProfile = ColorScienceProfile.KODAK_PORTRA,
                maxThreads = maxThreads
            )
            DetectedSceneType.LANDSCAPE_VIVID -> IspPipelineConfig(
                enableHdr10Merge = true,
                enableMfnr = true,
                enableColorMatch = true,
                enableLocalToneMap = true,
                enableGpuShaderPass = true,
                enableDslrBokeh = false,
                enableUpscale = preferredUpscale > 1,
                upscaleFactor = preferredUpscale,
                hdrStrength = 0.95f,
                mfnrStrength = 0.62f,
                shadowLift = 0.45f,
                highlightRecovery = 0.78f,
                microContrast = 0.56f,
                colorMatchStrength = 0.86f,
                sharpenStrength = 0.72f,
                bokehStrength = 0f,
                saturation = 1.22f,
                temperatureShift = 0.04f,
                colorProfile = ColorScienceProfile.FUJI_VELVIA,
                maxThreads = maxThreads
            )
            DetectedSceneType.MACRO_DETAIL -> IspPipelineConfig(
                enableHdr10Merge = true,
                enableMfnr = true,
                enableColorMatch = true,
                enableLocalToneMap = true,
                enableGpuShaderPass = true,
                enableDslrBokeh = true,
                enableUpscale = preferredUpscale > 1,
                upscaleFactor = preferredUpscale,
                hdrStrength = 0.82f,
                mfnrStrength = 0.72f,
                shadowLift = 0.38f,
                highlightRecovery = 0.62f,
                microContrast = 0.64f,
                colorMatchStrength = 0.82f,
                sharpenStrength = 0.82f,
                bokehStrength = 0.58f,
                saturation = 1.12f,
                temperatureShift = 0.02f,
                colorProfile = ColorScienceProfile.LEICA_M,
                maxThreads = maxThreads
            )
            DetectedSceneType.DAYLIGHT_BALANCED -> IspPipelineConfig(
                enableHdr10Merge = true,
                enableMfnr = true,
                enableColorMatch = true,
                enableLocalToneMap = true,
                enableGpuShaderPass = true,
                enableDslrBokeh = forceBokeh,
                enableUpscale = preferredUpscale > 1,
                upscaleFactor = preferredUpscale,
                hdrStrength = 0.86f,
                mfnrStrength = 0.68f,
                shadowLift = 0.44f,
                highlightRecovery = 0.68f,
                microContrast = 0.48f,
                colorMatchStrength = 0.84f,
                sharpenStrength = 0.66f,
                bokehStrength = if (forceBokeh) 0.42f else 0f,
                saturation = 1.10f,
                temperatureShift = 0.05f,
                colorProfile = ColorScienceProfile.LEICA_M,
                maxThreads = maxThreads
            )
        }
    }
}
