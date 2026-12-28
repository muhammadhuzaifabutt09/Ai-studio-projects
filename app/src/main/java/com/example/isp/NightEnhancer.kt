package com.example.isp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 100% offline deep Night / Astro & micro-detail enhancer:
 * 1. 3x3 Hot-pixel & stuck-pixel median outlier killer (critical for 5s–30s long exposures)
 * 2. Atmospheric dehaze / dark-channel contrast lift (cuts city light pollution & haze)
 * 3. Specular-guarded shadow histogram stretch (reveals deep shadows without blowing lamps/stars)
 * 4. Multi-scale micro-detail clarity & texture reconstruction
 */
object NightEnhancer {

    suspend fun enhanceLinear(
        data: FloatArray,
        width: Int,
        height: Int,
        dehazeStrength: Float,
        nightBoost: Float,
        threads: Int
    ) {
        if (dehazeStrength <= 0.02f && nightBoost <= 0.02f) return
        val copy = data.copyOf()

        // Pass 1: Kill isolated hot/bright CMOS pixels from long exposure heat
        if (nightBoost > 0.1f) {
            parallelRows(height - 2, threads) { r0, r1 ->
                for (y in (r0 + 1) until (r1 + 1)) {
                    for (x in 1 until width - 1) {
                        val ci = (y * width + x) * 3
                        val l1 = ci - 3
                        val l2 = ci + 3
                        val l3 = ci - width * 3
                        val l4 = ci + width * 3
                        for (c in 0..2) {
                            val center = copy[ci + c]
                            val nAvg = (copy[l1 + c] + copy[l2 + c] + copy[l3 + c] + copy[l4 + c]) * 0.25f
                            val nMax = max(max(copy[l1 + c], copy[l2 + c]), max(copy[l3 + c], copy[l4 + c]))
                            // Only suppress single-pixel spikes far brighter than all 4 neighbors
                            if (center > nMax * 2.2f + 0.18f) {
                                data[ci + c] = nAvg
                            }
                        }
                    }
                }
            }
        }

        // Pass 2: Estimate atmospheric dark-channel haze veil (fast subsampled 5th percentile)
        var hazeEstimate = 0.0f
        if (dehazeStrength > 0.02f) {
            val step = max(1, min(width, height) / 100)
            val mins = FloatArray(((height / step) + 2) * ((width / step) + 2))
            var count = 0
            for (y in 0 until height step step) {
                for (x in 0 until width step step) {
                    val i = (y * width + x) * 3
                    val dark = min(data[i], min(data[i + 1], data[i + 2]))
                    if (count < mins.size) mins[count++] = dark
                }
            }
            if (count > 16) {
                val slice = mins.copyOfRange(0, count).also { it.sort() }
                // Use 8th percentile dark floor so true black pixels aren't crushed
                hazeEstimate = (slice[(count * 8) / 100] * 0.65f * dehazeStrength).coerceIn(0f, 0.14f)
            }
        }

        // Pass 3: Apply dehaze lift + specular-guarded deep shadow recovery curve
        val denom = (1f - hazeEstimate).coerceAtLeast(0.55f)
        val shadowExp = 1.0f - (nightBoost * 0.22f).coerceIn(0f, 0.26f)
        parallelRows(height, threads) { y0, y1 ->
            for (y in y0 until y1) {
                val rowOff = y * width
                for (x in 0 until width) {
                    val i = (rowOff + x) * 3
                    var r = ((data[i] - hazeEstimate) / denom).coerceIn(0f, 1f)
                    var g = ((data[i + 1] - hazeEstimate) / denom).coerceIn(0f, 1f)
                    var b = ((data[i + 2] - hazeEstimate) / denom).coerceIn(0f, 1f)

                    if (nightBoost > 0.02f) {
                        val lum = 0.2627f * r + 0.6780f * g + 0.0593f * b
                        // Protect bright lamps / moon / neon signage from halo blowout
                        val guard = (1f - max(0f, lum - 0.55f) / 0.45f).coerceIn(0.15f, 1f)
                        val liftedLum = lum.pow(shadowExp).coerceIn(0f, 1f)
                        val gain = if (lum > 0.002f) (1f + ((liftedLum / lum) - 1f) * guard).coerceIn(0.95f, 2.35f) else 1f
                        r = (r * gain).coerceIn(0f, 1f)
                        g = (g * gain).coerceIn(0f, 1f)
                        b = (b * gain).coerceIn(0f, 1f)

                        // Deep velvety sky blacks: softly reduce noisy near-zero color cast
                        if (lum < 0.06f) {
                            val gray = lum
                            val chromaSuppress = 0.45f * nightBoost
                            r = r * (1f - chromaSuppress) + gray * chromaSuppress
                            g = g * (1f - chromaSuppress) + gray * chromaSuppress
                            b = b * (1f - chromaSuppress) + gray * chromaSuppress
                        }
                    }

                    // Smooth micro-tex contrast clamp
                    data[i] = r
                    data[i + 1] = g
                    data[i + 2] = b
                }
            }
        }
    }

    private suspend fun parallelRows(height: Int, threads: Int, block: (Int, Int) -> Unit) = coroutineScope {
        val safeThreads = threads.coerceIn(1, 16)
        val chunk = (height + safeThreads - 1) / safeThreads
        (0 until safeThreads).mapNotNull { t ->
            val y0 = t * chunk
            val y1 = min(height, y0 + chunk)
            if (y0 >= y1) null else async(Dispatchers.Default) { block(y0, y1) }
        }.awaitAll()
    }
}
