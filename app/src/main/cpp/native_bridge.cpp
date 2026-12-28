#include <android/bitmap.h>
#include <android/log.h>
#include <jni.h>

#include <chrono>
#include <memory>

#include "color_matcher.h"
#include "engine_core.h"
#include "hdr10_merger.h"
#include "mfnr_processor.h"
#include "tone_mapper.h"
#include "upscaler.h"
#include "video_frame_pipeline.h"

#define LOG_TAG "A52sNativeISP"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

using Clock = std::chrono::high_resolution_clock;

static double elapsedMs(Clock::time_point start, Clock::time_point end) {
    return std::chrono::duration<double, std::milli>(end - start).count();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_isp_NativeIspBridge_nativeGetEngineInfo(JNIEnv* env, jobject /* thiz */) {
    const unsigned cores = std::thread::hardware_concurrency();
    const char* simd = A52S_HAS_NEON ? "ARMv8.2-A NEON+FP16" : "Scalar/AutoVec";
    std::string info = "A52s C++17 ISP | " + std::string(simd) + " | " + std::to_string(cores) + " HW Threads";
    return env->NewStringUTF(info.c_str());
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_example_isp_NativeIspBridge_nativeProcessImage(
    JNIEnv* env,
    jobject /* thiz */,
    jintArray inputPixels,
    jint width,
    jint height,
    jintArray outputPixels,
    jint outWidth,
    jint outHeight,
    jboolean enableHdr10,
    jboolean enableMfnr,
    jboolean enableColorMatch,
    jboolean enableLtm,
    jboolean enableUpscale,
    jint upscaleFactor,
    jfloat hdrStrength,
    jfloat mfnrStrength,
    jfloat shadowLift,
    jfloat highlightRecovery,
    jfloat microContrast,
    jfloat colorStrength,
    jfloat sharpenStrength,
    jfloat saturation,
    jfloat temperatureShift,
    jint colorProfileId,
    jint targetThreads
) {
    auto tStart = Clock::now();
    a52s_isp::ThreadPool pool(targetThreads);
    a52s_isp::PipelineMetrics metrics;
    metrics.threadsUsed = pool.workerCount();

    const jint inLen = width * height;
    std::vector<uint32_t> rawIn(static_cast<size_t>(inLen));
    env->GetIntArrayRegion(inputPixels, 0, inLen, reinterpret_cast<jint*>(rawIn.data()));

    a52s_isp::ImageBufferF32 buf = a52s_isp::rgba8ToLinearF32(rawIn.data(), width, height, pool);

    if (enableMfnr) {
        auto s = Clock::now();
        buf = a52s_isp::MfnrProcessor::spatialBilateralDenoise(buf, mfnrStrength, pool);
        metrics.estimatedSnrGainDb = 3.6f * mfnrStrength;
        metrics.mfnrMs = elapsedMs(s, Clock::now());
    }

    if (enableHdr10) {
        auto s = Clock::now();
        buf = a52s_isp::Hdr10Merger::fuseSingleFrameHdr10(buf, hdrStrength, metrics.hdrMeta, pool);
        metrics.hdrMs = elapsedMs(s, Clock::now());
    } else {
        metrics.hdrMeta = a52s_isp::Hdr10Merger::analyzeDynamicMetadata(buf, pool);
    }

    if (enableColorMatch) {
        auto s = Clock::now();
        a52s_isp::ColorMatcher::applyAutoColorMatch(buf, colorProfileId, colorStrength, temperatureShift, saturation, pool);
        metrics.colorMs = elapsedMs(s, Clock::now());
    }

    if (enableLtm) {
        auto s = Clock::now();
        a52s_isp::LocalToneMapper::apply(buf, shadowLift, highlightRecovery, microContrast, pool);
        metrics.ltmMs = elapsedMs(s, Clock::now());
    }

    if (enableUpscale && upscaleFactor > 1) {
        auto s = Clock::now();
        buf = a52s_isp::HighResUpscaler::upscale(buf, upscaleFactor, sharpenStrength, pool);
        metrics.upscaleMs = elapsedMs(s, Clock::now());
    } else if (sharpenStrength > 0.02f) {
        auto s = Clock::now();
        a52s_isp::HighResUpscaler::applyAdaptiveSharpen(buf, sharpenStrength, pool);
        metrics.upscaleMs = elapsedMs(s, Clock::now());
    }

    metrics.outputWidth = buf.width;
    metrics.outputHeight = buf.height;

    const jint outCount = std::min(outWidth * outHeight, buf.width * buf.height);
    std::vector<uint32_t> rawOut(static_cast<size_t>(outCount));
    a52s_isp::linearF32ToRgba8(buf, rawOut.data(), pool);
    env->SetIntArrayRegion(outputPixels, 0, outCount, reinterpret_cast<const jint*>(rawOut.data()));

    metrics.totalMs = elapsedMs(tStart, Clock::now());
    LOGI("Processed %dx%d -> %dx%d in %.2fms (%d threads)", width, height, buf.width, buf.height, metrics.totalMs, metrics.threadsUsed);

    // Return compact telemetry array:
    // [hdrMs, mfnrMs, colorMs, ltmMs, upscaleMs, totalMs, threads, neonFlag, snrDb, maxCll, maxFall, kneeX]
    jdouble packed[12] = {
        metrics.hdrMs,
        metrics.mfnrMs,
        metrics.colorMs,
        metrics.ltmMs,
        metrics.upscaleMs,
        metrics.totalMs,
        static_cast<jdouble>(metrics.threadsUsed),
        metrics.neonEnabled ? 1.0 : 0.0,
        static_cast<jdouble>(metrics.estimatedSnrGainDb),
        static_cast<jdouble>(metrics.hdrMeta.maxCllNits),
        static_cast<jdouble>(metrics.hdrMeta.maxFallNits),
        static_cast<jdouble>(metrics.hdrMeta.kneePointX)
    };
    jdoubleArray result = env->NewDoubleArray(12);
    env->SetDoubleArrayRegion(result, 0, 12, packed);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_isp_NativeIspBridge_nativeProcessVideoFrame(
    JNIEnv* env,
    jobject /* thiz */,
    jintArray curPixels,
    jintArray prevPixels,
    jintArray outPixels,
    jint width,
    jint height,
    jfloat mfnrStrength,
    jfloat shadowLift,
    jfloat highlightRecovery,
    jfloat microContrast,
    jfloat colorStrength,
    jfloat sharpenStrength,
    jfloat saturation,
    jfloat temperatureShift,
    jint colorProfileId
) {
    const jint len = width * height;
    std::vector<uint32_t> cur(static_cast<size_t>(len));
    std::vector<uint32_t> out(static_cast<size_t>(len));
    env->GetIntArrayRegion(curPixels, 0, len, reinterpret_cast<jint*>(cur.data()));

    std::vector<uint32_t> prev;
    uint32_t* prevPtr = nullptr;
    if (prevPixels != nullptr) {
        prev.resize(static_cast<size_t>(len));
        env->GetIntArrayRegion(prevPixels, 0, len, reinterpret_cast<jint*>(prev.data()));
        prevPtr = prev.data();
    }

    a52s_isp::ThreadPool pool(8);
    a52s_isp::PipelineParams p;
    p.enableMfnr = mfnrStrength > 0.02f;
    p.enableColorMatch = colorStrength > 0.02f;
    p.enableLocalToneMap = true;
    p.mfnrStrength = mfnrStrength;
    p.shadowLift = shadowLift;
    p.highlightRecovery = highlightRecovery;
    p.microContrast = microContrast;
    p.colorMatchStrength = colorStrength;
    p.sharpenStrength = sharpenStrength;
    p.saturation = saturation;
    p.temperatureShift = temperatureShift;
    p.colorProfileId = colorProfileId;

    a52s_isp::VideoFramePipeline::processFrameRgba(cur.data(), prevPtr, out.data(), width, height, p, pool);
    env->SetIntArrayRegion(outPixels, 0, len, reinterpret_cast<const jint*>(out.data()));
}
