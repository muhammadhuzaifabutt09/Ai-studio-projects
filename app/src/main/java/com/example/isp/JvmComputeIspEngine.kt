package com.example.isp

import android.graphics.Bitmap
import com.example.isp.gl.AdrenoGpuPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Multi-threaded computational ISP engine (exact mathematical twin of app/src/main/cpp/).
 * Executes in parallel row strips across all available CPU cores using linear FP32 RGB buffers,
 * paired with the real OpenGL ES 3.x Adreno GPU finishing shader pass.
 */
object JvmComputeIspEngine {

    private val srgbToLinLut = FloatArray(256) { i ->
        val c = i / 255f
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    }

    private val linToSrgbLut = IntArray(4096) { i ->
        val c = i / 4095f
        val s = if (c <= 0.0031308f) c * 12.92f else (1.055f * c.pow(1f / 2.4f) - 0.055f)
        (s.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
    }

    private class LinearBuffer(val width: Int, val height: Int, val data: FloatArray = FloatArray(width * height * 3))

    suspend fun process(
        source: Bitmap,
        config: IspPipelineConfig,
        onStage: (IspStage) -> Unit
    ): ProcessedFrameResult {
        val totalStart = System.nanoTime()
        val threads = config.maxThreads.coerceIn(2, Runtime.getRuntime().availableProcessors().coerceAtLeast(2))
        onStage(IspStage.ANALYZE)
        val sceneAnalysis = SceneAnalyzer.analyze(source)

        val inW = source.width
        val inH = source.height
        val raw = IntArray(inW * inH)
        source.getPixels(raw, 0, inW, 0, 0, inW, inH)
        var buf = rgbaToLinear(raw, inW, inH, threads)

        var mfnrMs = 0.0
        var hdrMs = 0.0
        var colorMs = 0.0
        var ltmMs = 0.0
        var bokehMs = 0.0
        var gpuMs = 0.0
        var upscaleMs = 0.0
        var snrGainDb = 0f

        var nightEnhanceMs = 0.0
        if (config.enableNightEnhancer && (config.dehazeStrength > 0.02f || config.nightBoost > 0.02f)) {
            onStage(IspStage.NIGHT_ENHANCE)
            val s = System.nanoTime()
            NightEnhancer.enhanceLinear(
                data = buf.data,
                width = inW,
                height = inH,
                dehazeStrength = config.dehazeStrength,
                nightBoost = config.nightBoost,
                threads = threads
            )
            nightEnhanceMs = msSince(s)
        }

        if (config.enableMfnr && config.mfnrStrength > 0.02f) {
            onStage(IspStage.MFNR)
            val s = System.nanoTime()
            buf = spatialBilateralDenoise(buf, config.mfnrStrength, threads)
            snrGainDb = 3.6f * config.mfnrStrength
            mfnrMs = msSince(s)
        }

        val hdrMeta: Hdr10MetadataReport
        if (config.enableHdr10Merge && config.hdrStrength > 0.02f) {
            onStage(IspStage.HDR10)
            val s = System.nanoTime()
            buf = fuseSingleFrameHdr10(buf, config.hdrStrength, threads)
            hdrMeta = analyzeHdrMetadata(buf)
            hdrMs = msSince(s)
        } else {
            hdrMeta = analyzeHdrMetadata(buf)
        }

        if (config.enableColorMatch && config.colorMatchStrength > 0.02f) {
            onStage(IspStage.COLOR)
            val s = System.nanoTime()
            applyAutoColorMatch(
                buf = buf,
                profile = config.colorProfile,
                strength = config.colorMatchStrength,
                tempShift = config.temperatureShift,
                saturation = config.saturation,
                threads = threads
            )
            colorMs = msSince(s)
        }

        if (config.enableLocalToneMap) {
            onStage(IspStage.LTM)
            val s = System.nanoTime()
            applyLocalToneMap(buf, config.shadowLift, config.highlightRecovery, config.microContrast, threads)
            ltmMs = msSince(s)
        }

        if (config.enableDslrBokeh && config.bokehStrength > 0.04f) {
            onStage(IspStage.BOKEH)
            val s = System.nanoTime()
            buf = applyDslrOpticalBokeh(buf, config.bokehStrength, threads)
            bokehMs = msSince(s)
        }

        if (config.enableUpscale && config.upscaleFactor > 1) {
            onStage(IspStage.UPSCALE)
            val s = System.nanoTime()
            buf = upscaleCascaded(buf, config.upscaleFactor.coerceIn(2, 8), config.sharpenStrength, threads)
            upscaleMs = msSince(s)
        } else if (config.sharpenStrength > 0.02f) {
            val s = System.nanoTime()
            applyAdaptiveSharpen(buf, config.sharpenStrength, threads)
            upscaleMs = msSince(s)
        }

        val outPixels = linearToRgba(buf, threads)
        var outBitmap = Bitmap.createBitmap(buf.width, buf.height, Bitmap.Config.ARGB_8888)
        outBitmap.setPixels(outPixels, 0, buf.width, 0, 0, buf.width, buf.height)

        var gpuUsed = false
        if (config.enableGpuShaderPass) {
            onStage(IspStage.GPU)
            val s = System.nanoTime()
            val glBitmap = AdrenoGpuPipeline.applyFinishingShader(outBitmap, config)
            if (glBitmap != null) {
                outBitmap = glBitmap
                gpuUsed = true
            }
            gpuMs = msSince(s)
        }

        onStage(IspStage.DONE)
        val totalMs = msSince(totalStart)
        return ProcessedFrameResult(
            bitmap = outBitmap,
            benchmark = PipelineBenchmark(
                backendName = if (gpuUsed) "Max-Core ISP + OpenGL ES 3.x" else "Max-Core CPU Float32 ISP",
                gpuAccelerated = gpuUsed,
                neonEnabled = false,
                threadsUsed = threads,
                hdrMs = hdrMs,
                mfnrMs = mfnrMs,
                colorMs = colorMs,
                ltmMs = ltmMs,
                bokehMs = bokehMs,
                nightEnhanceMs = nightEnhanceMs,
                gpuShaderMs = gpuMs,
                upscaleMs = upscaleMs,
                totalMs = totalMs,
                inputWidth = inW,
                inputHeight = inH,
                outputWidth = outBitmap.width,
                outputHeight = outBitmap.height,
                estimatedSnrGainDb = snrGainDb,
                hdrMeta = hdrMeta,
                sceneAnalysis = sceneAnalysis
            )
        )
    }

    suspend fun processBurst(
        frames: List<Bitmap>,
        config: IspPipelineConfig,
        onStage: (IspStage) -> Unit
    ): ProcessedFrameResult {
        val totalStart = System.nanoTime()
        val threads = config.maxThreads.coerceIn(2, Runtime.getRuntime().availableProcessors().coerceAtLeast(2))
        val ref = frames.first()
        val w = ref.width.coerceAtMost(1280)
        val h = (ref.height * (w.toFloat() / ref.width.toFloat())).toInt().coerceAtLeast(16)

        val buffers = frames.map { bmp ->
            val scaled = if (bmp.width == w && bmp.height == h) bmp else Bitmap.createScaledBitmap(bmp, w, h, true)
            val px = IntArray(w * h)
            scaled.getPixels(px, 0, w, 0, 0, w, h)
            rgbaToLinear(px, w, h, threads)
        }

        onStage(IspStage.MFNR)
        val mStart = System.nanoTime()
        val merged = mergeTemporalBurst(buffers, config.mfnrStrength, threads)
        val mfnrMs = msSince(mStart)
        val snrGainDb = (10.0 * log10(buffers.size.toDouble())).toFloat() * config.mfnrStrength + 1.5f * config.mfnrStrength

        onStage(IspStage.HDR10)
        val hStart = System.nanoTime()
        val hdrBuf = fuseSingleFrameHdr10(merged, config.hdrStrength, threads)
        val hdrMeta = analyzeHdrMetadata(hdrBuf)
        val hdrMs = msSince(hStart)

        onStage(IspStage.COLOR)
        val cStart = System.nanoTime()
        applyAutoColorMatch(hdrBuf, config.colorProfile, config.colorMatchStrength, config.temperatureShift, config.saturation, threads)
        val colorMs = msSince(cStart)

        onStage(IspStage.LTM)
        val lStart = System.nanoTime()
        applyLocalToneMap(hdrBuf, config.shadowLift, config.highlightRecovery, config.microContrast, threads)
        val ltmMs = msSince(lStart)

        var bokehMs = 0.0
        val bokehBuf = if (config.enableDslrBokeh && config.bokehStrength > 0.04f) {
            onStage(IspStage.BOKEH)
            val bStart = System.nanoTime()
            val res = applyDslrOpticalBokeh(hdrBuf, config.bokehStrength, threads)
            bokehMs = msSince(bStart)
            res
        } else hdrBuf

        val outBuf = if (config.enableUpscale && config.upscaleFactor > 1) {
            onStage(IspStage.UPSCALE)
            upscaleCascaded(bokehBuf, config.upscaleFactor.coerceIn(2, 8), config.sharpenStrength, threads)
        } else {
            applyAdaptiveSharpen(bokehBuf, config.sharpenStrength, threads)
            bokehBuf
        }

        val outPixels = linearToRgba(outBuf, threads)
        val outBitmap = Bitmap.createBitmap(outBuf.width, outBuf.height, Bitmap.Config.ARGB_8888)
        outBitmap.setPixels(outPixels, 0, outBuf.width, 0, 0, outBuf.width, outBuf.height)
        onStage(IspStage.DONE)

        return ProcessedFrameResult(
            bitmap = outBitmap,
            benchmark = PipelineBenchmark(
                backendName = "Burst MFNR (${buffers.size}x) + ISP",
                gpuAccelerated = false,
                neonEnabled = false,
                threadsUsed = threads,
                hdrMs = hdrMs,
                mfnrMs = mfnrMs,
                colorMs = colorMs,
                ltmMs = ltmMs,
                bokehMs = bokehMs,
                gpuShaderMs = 0.0,
                upscaleMs = 0.0,
                totalMs = msSince(totalStart),
                inputWidth = w,
                inputHeight = h,
                outputWidth = outBitmap.width,
                outputHeight = outBitmap.height,
                estimatedSnrGainDb = snrGainDb,
                hdrMeta = hdrMeta
            )
        )
    }

    private suspend fun parallelRows(height: Int, threads: Int, block: (Int, Int) -> Unit) = coroutineScope {
        val chunk = (height + threads - 1) / threads
        (0 until threads).mapNotNull { t ->
            val y0 = t * chunk
            val y1 = min(height, y0 + chunk)
            if (y0 >= y1) null else async(Dispatchers.Default) { block(y0, y1) }
        }.awaitAll()
    }

    private suspend fun rgbaToLinear(pixels: IntArray, w: Int, h: Int, threads: Int): LinearBuffer {
        val out = LinearBuffer(w, h)
        parallelRows(h, threads) { y0, y1 ->
            val d = out.data
            for (y in y0 until y1) {
                val rowOff = y * w
                for (x in 0 until w) {
                    val c = pixels[rowOff + x]
                    val idx = (rowOff + x) * 3
                    d[idx] = srgbToLinLut[(c shr 16) and 0xFF]
                    d[idx + 1] = srgbToLinLut[(c shr 8) and 0xFF]
                    d[idx + 2] = srgbToLinLut[c and 0xFF]
                }
            }
        }
        return out
    }

    private suspend fun linearToRgba(src: LinearBuffer, threads: Int): IntArray {
        val w = src.width
        val h = src.height
        val out = IntArray(w * h)
        val d = src.data
        parallelRows(h, threads) { y0, y1 ->
            for (y in y0 until y1) {
                val rowOff = y * w
                for (x in 0 until w) {
                    val idx = (rowOff + x) * 3
                    val r = linToSrgbLut[(d[idx].coerceIn(0f, 1f) * 4095f + 0.5f).toInt()]
                    val g = linToSrgbLut[(d[idx + 1].coerceIn(0f, 1f) * 4095f + 0.5f).toInt()]
                    val b = linToSrgbLut[(d[idx + 2].coerceIn(0f, 1f) * 4095f + 0.5f).toInt()]
                    out[rowOff + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        return out
    }

    private suspend fun mergeTemporalBurst(frames: List<LinearBuffer>, strength: Float, threads: Int): LinearBuffer {
        val ref = frames[0]
        val w = ref.width
        val h = ref.height
        val out = LinearBuffer(w, h)
        val sigma = 0.048f + (1f - strength) * 0.025f
        val inv2Sig2 = 1f / (2f * sigma * sigma)
        parallelRows(h, threads) { y0, y1 ->
            for (y in y0 until y1) {
                val rowOff = y * w
                for (x in 0 until w) {
                    val idx = (rowOff + x) * 3
                    val rr = ref.data[idx]
                    val rg = ref.data[idx + 1]
                    val rb = ref.data[idx + 2]
                    var sr = rr; var sg = rg; var sb = rb; var sw = 1f
                    for (f in 1 until frames.size) {
                        val fd = frames[f].data
                        val dr = fd[idx] - rr
                        val dg = fd[idx + 1] - rg
                        val db = fd[idx + 2] - rb
                        val d2 = (dr * dr + dg * dg + db * db) / 3f
                        val wt = exp(-d2 * inv2Sig2) * strength
                        sr += fd[idx] * wt
                        sg += fd[idx + 1] * wt
                        sb += fd[idx + 2] * wt
                        sw += wt
                    }
                    val inv = 1f / sw
                    out.data[idx] = sr * inv
                    out.data[idx + 1] = sg * inv
                    out.data[idx + 2] = sb * inv
                }
            }
        }
        return spatialBilateralDenoise(out, strength * 0.55f, threads)
    }

    private suspend fun spatialBilateralDenoise(src: LinearBuffer, strength: Float, threads: Int): LinearBuffer {
        val w = src.width
        val h = src.height
        val out = LinearBuffer(w, h)
        val radius = if (strength > 0.6f) 2 else 1
        val sigmaS = 1.4f + strength * 1.2f
        val invS = 1f / (2f * sigmaS * sigmaS)
        val sigmaL = 0.030f + strength * 0.042f
        val sigmaC = 0.068f + strength * 0.095f
        val invL = 1f / (2f * sigmaL * sigmaL)
        val invC = 1f / (2f * sigmaC * sigmaC)
        val sd = src.data
        val od = out.data

        parallelRows(h, threads) { y0, y1 ->
            for (y in y0 until y1) {
                for (x in 0 until w) {
                    val ci = (y * w + x) * 3
                    val cr = sd[ci]; val cg = sd[ci + 1]; val cb = sd[ci + 2]
                    val cy = luma2020(cr, cg, cb)
                    val cu = cb - cy
                    val cv = cr - cy

                    var sumY = 0f; var sumU = 0f; var sumV = 0f
                    var sumWY = 0f; var sumWC = 0f

                    for (dy in -radius..radius) {
                        val ny = (y + dy).coerceIn(0, h - 1)
                        val rowBase = ny * w
                        for (dx in -radius..radius) {
                            val nx = (x + dx).coerceIn(0, w - 1)
                            val ni = (rowBase + nx) * 3
                            val nr = sd[ni]; val ng = sd[ni + 1]; val nb = sd[ni + 2]
                            val nY = luma2020(nr, ng, nb)
                            val nu = nb - nY
                            val nv = nr - nY

                            val ws = exp(-(dx * dx + dy * dy) * invS)
                            val dl = nY - cy
                            val wy = ws * exp(-(dl * dl) * invL)
                            val dc = (nu - cu) * (nu - cu) + (nv - cv) * (nv - cv)
                            val wc = ws * exp(-dc * invC)

                            sumY += nY * wy; sumWY += wy
                            sumU += nu * wc; sumV += nv * wc; sumWC += wc
                        }
                    }

                    val fy = sumY / (sumWY + 1e-6f)
                    val fu = sumU / (sumWC + 1e-6f)
                    val fv = sumV / (sumWC + 1e-6f)
                    val r = fv + fy
                    val b = fu + fy
                    val g = (fy - 0.2627f * r - 0.0593f * b) / 0.6780f
                    od[ci] = r.coerceIn(0f, 1f)
                    od[ci + 1] = g.coerceIn(0f, 1f)
                    od[ci + 2] = b.coerceIn(0f, 1f)
                }
            }
        }
        return out
    }

    private suspend fun fuseSingleFrameHdr10(base: LinearBuffer, strength: Float, threads: Int): LinearBuffer {
        val w = base.width
        val h = base.height
        val out = LinearBuffer(w, h)
        val evLow = 2f.pow(-1.35f * strength)
        val evHigh = 2f.pow(1.35f * strength)
        val bd = base.data
        val od = out.data
        parallelRows(h, threads) { y0, y1 ->
            for (y in y0 until y1) {
                val rowOff = y * w
                for (x in 0 until w) {
                    val i = (rowOff + x) * 3
                    val r = bd[i]; val g = bd[i + 1]; val b = bd[i + 2]
                    val ur = (r * evLow).coerceIn(0f, 1f)
                    val ug = (g * evLow).coerceIn(0f, 1f)
                    val ub = (b * evLow).coerceIn(0f, 1f)
                    val or = (r * evHigh).coerceIn(0f, 1f)
                    val og = (g * evHigh).coerceIn(0f, 1f)
                    val ob = (b * evHigh).coerceIn(0f, 1f)

                    val wu = exposednessWeight(luma2020(ur, ug, ub))
                    val wb = exposednessWeight(luma2020(r, g, b)) * 1.15f
                    val wo = exposednessWeight(luma2020(or, og, ob))
                    val inv = 1f / (wu + wb + wo + 1e-5f)

                    od[i] = (ur * wu + r * wb + or * wo) * inv
                    od[i + 1] = (ug * wu + g * wb + og * wo) * inv
                    od[i + 2] = (ub * wu + b * wb + ob * wo) * inv
                }
            }
        }
        return out
    }

    private fun analyzeHdrMetadata(buf: LinearBuffer): Hdr10MetadataReport {
        val bins = IntArray(256)
        val d = buf.data
        val step = max(1, (buf.width * buf.height) / 16_000)
        var maxL = 0f
        var sumL = 0.0
        var count = 0
        var p = 0
        while (p < buf.width * buf.height) {
            val idx = p * 3
            val l = luma2020(d[idx], d[idx + 1], d[idx + 2]).coerceIn(0f, 1f)
            bins[(sqrt(l) * 255f).toInt().coerceIn(0, 255)]++
            if (l > maxL) maxL = l
            sumL += l
            count++
            p += step
        }
        var acc = 0
        var p75 = 0.72f
        val target = (count * 75) / 100
        for (i in bins.indices) {
            acc += bins[i]
            if (acc >= target) {
                p75 = i / 255f
                break
            }
        }
        return Hdr10MetadataReport(
            maxCllNits = (maxL * 1000f).coerceIn(120f, 1200f),
            maxFallNits = ((sumL / max(1, count)) * 1000.0).toFloat().coerceIn(40f, 600f),
            kneePointX = p75.coerceIn(0.35f, 0.90f),
            kneePointY = (p75 * 1.08f).coerceIn(0.45f, 0.95f)
        )
    }

    private suspend fun applyAutoColorMatch(
        buf: LinearBuffer,
        profile: ColorScienceProfile,
        strength: Float,
        tempShift: Float,
        saturation: Float,
        threads: Int
    ) {
        val d = buf.data
        val step = max(1, min(buf.width, buf.height) / 120)
        var sumR = 0.0; var sumG = 0.0; var sumB = 0.0
        for (y in 0 until buf.height step step) {
            for (x in 0 until buf.width step step) {
                val i = (y * buf.width + x) * 3
                sumR += d[i].coerceIn(0.001f, 0.99f).toDouble().pow(6.0)
                sumG += d[i + 1].coerceIn(0.001f, 0.99f).toDouble().pow(6.0)
                sumB += d[i + 2].coerceIn(0.001f, 0.99f).toDouble().pow(6.0)
            }
        }
        val er = max(1e-9, sumR).pow(1.0 / 6.0).toFloat()
        val eg = max(1e-9, sumG).pow(1.0 / 6.0).toFloat()
        val eb = max(1e-9, sumB).pow(1.0 / 6.0).toFloat()
        val avg = (er + eg + eb) / 3f
        val gR = 1f + ((avg / max(1e-4f, er)).coerceIn(0.8f, 1.25f) * (1f + tempShift * 0.18f) - 1f) * (0.55f * strength)
        val gG = 1f + ((avg / max(1e-4f, eg)).coerceIn(0.85f, 1.18f) - 1f) * (0.55f * strength)
        val gB = 1f + ((avg / max(1e-4f, eb)).coerceIn(0.8f, 1.25f) * (1f - tempShift * 0.18f) - 1f) * (0.55f * strength)

        val labTarget = when (profile) {
            ColorScienceProfile.LEICA_M -> floatArrayOf(50f, 1.4f, 3.2f, 27.5f, 11.5f, 13.0f)
            ColorScienceProfile.KODAK_PORTRA -> floatArrayOf(56f, 3.2f, 8.8f, 23f, 10.5f, 12.5f)
            ColorScienceProfile.ZEISS_CINEMA -> floatArrayOf(48f, -1.8f, 2.2f, 28f, 14f, 16.5f)
            ColorScienceProfile.FUJI_VELVIA -> floatArrayOf(51.5f, -2.5f, 4.5f, 29f, 16.5f, 18f)
            ColorScienceProfile.DSLR_NATURAL -> floatArrayOf(52f, 0.5f, 1.8f, 25.5f, 12f, 13.5f)
        }

        // Compute rough LAB stats from subsampled grid
        var sL = 0.0; var sA = 0.0; var sB = 0.0
        var qL = 0.0; var qA = 0.0; var qB = 0.0; var cnt = 0
        val tmp = FloatArray(3)
        for (y in 0 until buf.height step step) {
            for (x in 0 until buf.width step step) {
                val i = (y * buf.width + x) * 3
                val r = (d[i] * gR).coerceIn(0f, 1f)
                val g = (d[i + 1] * gG).coerceIn(0f, 1f)
                val b = (d[i + 2] * gB).coerceIn(0f, 1f)
                rgbToLab(r, g, b, tmp)
                sL += tmp[0]; sA += tmp[1]; sB += tmp[2]
                qL += tmp[0] * tmp[0]; qA += tmp[1] * tmp[1]; qB += tmp[2] * tmp[2]
                cnt++
            }
        }
        val n = max(1, cnt).toDouble()
        val mL = (sL / n).toFloat(); val mA = (sA / n).toFloat(); val mB = (sB / n).toFloat()
        val sdL = sqrt(max(1.0, qL / n - mL * mL)).toFloat()
        val sdA = sqrt(max(1.0, qA / n - mA * mA)).toFloat()
        val sdB = sqrt(max(1.0, qB / n - mB * mB)).toFloat()
        val kL = (labTarget[3] / max(4f, sdL)).coerceIn(0.78f, 1.28f)
        val kA = (labTarget[4] / max(4f, sdA)).coerceIn(0.78f, 1.28f)
        val kB = (labTarget[5] / max(4f, sdB)).coerceIn(0.78f, 1.28f)
        val blend = 0.35f * strength

        parallelRows(buf.height, threads) { y0, y1 ->
            val localLab = FloatArray(3)
            val localRgb = FloatArray(3)
            for (y in y0 until y1) {
                val rowOff = y * buf.width
                for (x in 0 until buf.width) {
                    val i = (rowOff + x) * 3
                    rgbToLab(
                        (d[i] * gR).coerceIn(0f, 1f),
                        (d[i + 1] * gG).coerceIn(0f, 1f),
                        (d[i + 2] * gB).coerceIn(0f, 1f),
                        localLab
                    )
                    val tL = (localLab[0] - mL) * kL + labTarget[0]
                    val tA = (localLab[1] - mA) * kA + labTarget[1]
                    val tB = (localLab[2] - mB) * kB + labTarget[2]
                    labToRgb(
                        (localLab[0] + (tL - localLab[0]) * blend).coerceIn(0f, 100f),
                        ((localLab[1] + (tA - localLab[1]) * blend) * saturation).coerceIn(-110f, 110f),
                        ((localLab[2] + (tB - localLab[2]) * blend) * saturation).coerceIn(-110f, 110f),
                        localRgb
                    )
                    d[i] = localRgb[0]; d[i + 1] = localRgb[1]; d[i + 2] = localRgb[2]
                }
            }
        }
    }

    private suspend fun applyLocalToneMap(
        buf: LinearBuffer,
        shadowLift: Float,
        highlightRecovery: Float,
        microContrast: Float,
        threads: Int
    ) {
        val w = buf.width
        val h = buf.height
        val d = buf.data
        val luma = FloatArray(w * h)
        val blurH = FloatArray(w * h)
        val base = FloatArray(w * h)
        parallelRows(h, threads) { y0, y1 ->
            for (y in y0 until y1) {
                val off = y * w
                for (x in 0 until w) {
                    val i = (off + x) * 3
                    luma[off + x] = luma2020(d[i], d[i + 1], d[i + 2])
                }
            }
        }
        val radius = (min(w, h) / 48).coerceIn(4, 16)
        val inv = 1f / (2 * radius + 1)
        parallelRows(h, threads) { y0, y1 ->
            for (y in y0 until y1) {
                val off = y * w
                var sum = 0f
                for (dx in -radius..radius) sum += luma[off + dx.coerceIn(0, w - 1)]
                blurH[off] = sum * inv
                for (x in 1 until w) {
                    sum += luma[off + (x + radius).coerceAtMost(w - 1)] - luma[off + (x - radius - 1).coerceAtLeast(0)]
                    blurH[off + x] = sum * inv
                }
            }
        }
        for (x in 0 until w) {
            var sum = 0f
            for (dy in -radius..radius) sum += blurH[dy.coerceIn(0, h - 1) * w + x]
            base[x] = sum * inv
            for (y in 1 until h) {
                sum += blurH[(y + radius).coerceAtMost(h - 1) * w + x] - blurH[(y - radius - 1).coerceAtLeast(0) * w + x]
                base[y * w + x] = sum * inv
            }
        }
        parallelRows(h, threads) { y0, y1 ->
            for (y in y0 until y1) {
                val off = y * w
                for (x in 0 until w) {
                    val i = (off + x) * 3
                    val yCur = max(1e-4f, luma[off + x])
                    val yBase = max(1e-4f, base[off + x])
                    val detail = yCur / yBase
                    val shW = (1f - yBase.coerceIn(0f, 1f)).pow(2.4f)
                    val shGain = 1f + shadowLift * 1.15f * shW
                    val hlW = ((yBase - 0.35f) / 0.65f).coerceIn(0f, 1f).pow(2f)
                    val hlGain = 1f - highlightRecovery * 0.34f * hlW
                    val targetY = yBase * shGain * hlGain * detail.coerceIn(0.25f, 4f).pow(1f + microContrast * 0.55f)
                    val ratio = (targetY / yCur).coerceIn(0.4f, 3.2f)
                    val r = acesFilmic(d[i] * ratio * 1.08f)
                    val g = acesFilmic(d[i + 1] * ratio * 1.08f)
                    val b = acesFilmic(d[i + 2] * ratio * 1.08f)
                    d[i] = (d[i] * 0.18f + r * 0.82f).coerceIn(0f, 1f)
                    d[i + 1] = (d[i + 1] * 0.18f + g * 0.82f).coerceIn(0f, 1f)
                    d[i + 2] = (d[i + 2] * 0.18f + b * 0.82f).coerceIn(0f, 1f)
                }
            }
        }
    }

    /**
     * Optical DSLR shallow depth-of-field bokeh falloff:
     * Keeps the elliptical subject zone razor-sharp while smoothly blending surrounding background
     * with a separable multi-tap soft bokeh blur mimicking an f/1.4 prime lens.
     */
    private suspend fun applyDslrOpticalBokeh(src: LinearBuffer, strength: Float, threads: Int): LinearBuffer {
        val w = src.width
        val h = src.height
        val s = strength.coerceIn(0f, 1f)
        val radius = (min(w, h) / 68).coerceIn(3, 12)
        val blurH = FloatArray(w * h * 3)
        val blurred = FloatArray(w * h * 3)
        val sd = src.data

        // Fast separable box-Gaussian pass (horizontal)
        val inv = 1f / (2 * radius + 1)
        parallelRows(h, threads) { y0, y1 ->
            for (y in y0 until y1) {
                val off = y * w
                var sr = 0f; var sg = 0f; var sb = 0f
                for (dx in -radius..radius) {
                    val i = (off + dx.coerceIn(0, w - 1)) * 3
                    sr += sd[i]; sg += sd[i + 1]; sb += sd[i + 2]
                }
                blurH[off * 3] = sr * inv; blurH[off * 3 + 1] = sg * inv; blurH[off * 3 + 2] = sb * inv
                for (x in 1 until w) {
                    val iOut = (off + (x - radius - 1).coerceAtLeast(0)) * 3
                    val iIn = (off + (x + radius).coerceAtMost(w - 1)) * 3
                    sr += sd[iIn] - sd[iOut]; sg += sd[iIn + 1] - sd[iOut + 1]; sb += sd[iIn + 2] - sd[iOut + 2]
                    val o = (off + x) * 3
                    blurH[o] = sr * inv; blurH[o + 1] = sg * inv; blurH[o + 2] = sb * inv
                }
            }
        }
        // Vertical pass
        for (x in 0 until w) {
            var sr = 0f; var sg = 0f; var sb = 0f
            for (dy in -radius..radius) {
                val i = (dy.coerceIn(0, h - 1) * w + x) * 3
                sr += blurH[i]; sg += blurH[i + 1]; sb += blurH[i + 2]
            }
            val i0 = x * 3
            blurred[i0] = sr * inv; blurred[i0 + 1] = sg * inv; blurred[i0 + 2] = sb * inv
            for (y in 1 until h) {
                val iOut = ((y - radius - 1).coerceAtLeast(0) * w + x) * 3
                val iIn = ((y + radius).coerceAtMost(h - 1) * w + x) * 3
                sr += blurH[iIn] - blurH[iOut]; sg += blurH[iIn + 1] - blurH[iOut + 1]; sb += blurH[iIn + 2] - blurH[iOut + 2]
                val o = (y * w + x) * 3
                blurred[o] = sr * inv; blurred[o + 1] = sg * inv; blurred[o + 2] = sb * inv
            }
        }

        val out = LinearBuffer(w, h)
        val od = out.data
        val cx = w * 0.5f
        val cy = h * 0.46f
        val rx = w * 0.34f
        val ry = h * 0.38f

        parallelRows(h, threads) { y0, y1 ->
            for (y in y0 until y1) {
                val dy = (y - cy) / ry
                val off = y * w
                for (x in 0 until w) {
                    val dx = (x - cx) / rx
                    val dist = sqrt(dx * dx + dy * dy)
                    // Smooth optical feather outside central subject ellipse
                    val mask = ((dist - 0.65f) / 0.85f).coerceIn(0f, 1f)
                    val blend = mask * mask * (3f - 2f * mask) * (0.85f * s)
                    val i = (off + x) * 3
                    od[i] = sd[i] * (1f - blend) + blurred[i] * blend
                    od[i + 1] = sd[i + 1] * (1f - blend) + blurred[i + 1] * blend
                    od[i + 2] = sd[i + 2] * (1f - blend) + blurred[i + 2] * blend
                }
            }
        }
        return out
    }

    private suspend fun upscaleCascaded(src: LinearBuffer, factor: Int, sharpen: Float, threads: Int): LinearBuffer {
        var current = src
        var remaining = factor.coerceIn(2, 8)
        while (remaining >= 2) {
            if (max(current.width, current.height) * 2 > 3840) break
            val step = if (remaining == 3) 3 else 2
            current = upscaleCatmullRom(current, step, 0f, threads)
            remaining /= step
        }
        if (sharpen > 0.02f) applyAdaptiveSharpen(current, sharpen, threads)
        return current
    }

    private suspend fun upscaleCatmullRom(src: LinearBuffer, scale: Int, sharpen: Float, threads: Int): LinearBuffer {
        val sw = src.width
        val sh = src.height
        val dw = sw * scale
        val dh = sh * scale
        val dst = LinearBuffer(dw, dh)
        val sd = src.data
        val dd = dst.data
        parallelRows(dh, threads) { y0, y1 ->
            val wy = FloatArray(4)
            val wx = FloatArray(4)
            for (y in y0 until y1) {
                val sy = (y + 0.5f) / scale - 0.5f
                val iy = floor(sy).toInt()
                val fy = sy - iy
                for (k in -1..2) wy[k + 1] = catmullRom(fy - k)
                for (x in 0 until dw) {
                    val sx = (x + 0.5f) / scale - 0.5f
                    val ix = floor(sx).toInt()
                    val fx = sx - ix
                    for (k in -1..2) wx[k + 1] = catmullRom(fx - k)
                    var or = 0f; var og = 0f; var ob = 0f
                    var mnR = 1f; var mnG = 1f; var mnB = 1f
                    var mxR = 0f; var mxG = 0f; var mxB = 0f
                    for (ky in -1..2) {
                        val py = (iy + ky).coerceIn(0, sh - 1)
                        val wky = wy[ky + 1]
                        for (kx in -1..2) {
                            val px = (ix + kx).coerceIn(0, sw - 1)
                            val wt = wky * wx[kx + 1]
                            val pi = (py * sw + px) * 3
                            val pr = sd[pi]; val pg = sd[pi + 1]; val pb = sd[pi + 2]
                            or += pr * wt; og += pg * wt; ob += pb * wt
                            if (kx in 0..1 && ky in 0..1) {
                                mnR = min(mnR, pr); mxR = max(mxR, pr)
                                mnG = min(mnG, pg); mxG = max(mxG, pg)
                                mnB = min(mnB, pb); mxB = max(mxB, pb)
                            }
                        }
                    }
                    val oi = (y * dw + x) * 3
                    dd[oi] = or.coerceIn(mnR, mxR)
                    dd[oi + 1] = og.coerceIn(mnG, mxG)
                    dd[oi + 2] = ob.coerceIn(mnB, mxB)
                }
            }
        }
        if (sharpen > 0.02f) applyAdaptiveSharpen(dst, sharpen, threads)
        return dst
    }

    private suspend fun applyAdaptiveSharpen(buf: LinearBuffer, strength: Float, threads: Int) {
        val w = buf.width
        val h = buf.height
        val copy = buf.data.copyOf()
        val d = buf.data
        val amt = strength.coerceIn(0f, 1f) * 1.1f
        parallelRows(h - 2, threads) { r0, r1 ->
            for (y in (r0 + 1) until (r1 + 1)) {
                for (x in 1 until w - 1) {
                    val ci = (y * w + x) * 3
                    val li = ci - 3; val ri = ci + 3
                    val ui = ci - w * 3; val di = ci + w * 3
                    val yc = luma2020(copy[ci], copy[ci + 1], copy[ci + 2])
                    val yl = luma2020(copy[li], copy[li + 1], copy[li + 2])
                    val yr = luma2020(copy[ri], copy[ri + 1], copy[ri + 2])
                    val yu = luma2020(copy[ui], copy[ui + 1], copy[ui + 2])
                    val yd = luma2020(copy[di], copy[di + 1], copy[di + 2])
                    val mn = min(yc, min(min(yl, yr), min(yu, yd)))
                    val mx = max(yc, max(max(yl, yr), max(yu, yd)))
                    val gate = ((mx - mn) * 3.5f).coerceIn(0f, 1f) * (1f - max(0f, mx - 0.85f) * 4f).coerceIn(0f, 1f)
                    val k = amt * gate
                    for (c in 0..2) {
                        val avg = (copy[li + c] + copy[ri + c] + copy[ui + c] + copy[di + c]) * 0.25f
                        d[ci + c] = (copy[ci + c] + (copy[ci + c] - avg) * k).coerceIn(0f, 1f)
                    }
                }
            }
        }
    }

    private fun exposednessWeight(luma: Float): Float {
        val d = sqrt(luma.coerceIn(0f, 1f)) - 0.48f
        return exp(-(d * d) / (2f * 0.22f * 0.22f))
    }

    private fun catmullRom(t: Float): Float {
        val a = abs(t)
        return when {
            a <= 1f -> (1.5f * a - 2.5f) * a * a + 1f
            a < 2f -> ((-0.5f * a + 2.5f) * a - 4f) * a + 2f
            else -> 0f
        }
    }

    private fun acesFilmic(x: Float): Float =
        ((x * (2.51f * x + 0.03f)) / (x * (2.43f * x + 0.59f) + 0.14f)).coerceIn(0f, 1f)

    private fun luma2020(r: Float, g: Float, b: Float): Float =
        0.2627f * r + 0.6780f * g + 0.0593f * b

    private fun rgbToLab(r: Float, g: Float, b: Float, out: FloatArray) {
        val x = (0.4124564f * r + 0.3575761f * g + 0.1804375f * b) / 0.95047f
        val y = 0.2126729f * r + 0.7151522f * g + 0.0721750f * b
        val z = (0.0193339f * r + 0.1191920f * g + 0.9503041f * b) / 1.08883f
        val fx = if (x > 0.008856f) cbrt(x) else (7.787f * x + 16f / 116f)
        val fy = if (y > 0.008856f) cbrt(y) else (7.787f * y + 16f / 116f)
        val fz = if (z > 0.008856f) cbrt(z) else (7.787f * z + 16f / 116f)
        out[0] = 116f * fy - 16f
        out[1] = 500f * (fx - fy)
        out[2] = 200f * (fy - fz)
    }

    private fun labToRgb(l: Float, a: Float, b: Float, out: FloatArray) {
        val fy = (l + 16f) / 116f
        val fx = a / 500f + fy
        val fz = fy - b / 200f
        val x = (if (fx * fx * fx > 0.008856f) fx * fx * fx else (fx - 16f / 116f) / 7.787f) * 0.95047f
        val y = if (fy * fy * fy > 0.008856f) fy * fy * fy else (fy - 16f / 116f) / 7.787f
        val z = (if (fz * fz * fz > 0.008856f) fz * fz * fz else (fz - 16f / 116f) / 7.787f) * 1.08883f
        out[0] = (3.2404542f * x - 1.5371385f * y - 0.4985314f * z).coerceIn(0f, 1f)
        out[1] = (-0.9692660f * x + 1.8760108f * y + 0.0415560f * z).coerceIn(0f, 1f)
        out[2] = (0.0556434f * x - 0.2040259f * y + 1.0572252f * z).coerceIn(0f, 1f)
    }

    private fun msSince(startNs: Long): Double = (System.nanoTime() - startNs) / 1_000_000.0
}
