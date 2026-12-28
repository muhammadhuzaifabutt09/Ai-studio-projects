package com.example.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Display
import android.view.Surface
import com.example.media.MediaStoreHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume

data class CameraLensOption(
    val cameraId: String,
    val label: String,
    val isFront: Boolean,
    val focalMm: Float,
    val isLevel3: Boolean,
    val supportsRaw: Boolean,
    val supportsHdr10: Boolean
)

data class ManualProSettings(
    val isoAuto: Boolean = true,
    val iso: Int = 100,
    val shutterAuto: Boolean = true,
    val shutterNs: Long = 1_000_000_000L / 250L,
    val focusAuto: Boolean = true,
    val focusDiopter: Float = 0f,
    val wbAuto: Boolean = true,
    val wbKelvin: Int = 5500,
    val evStep: Int = 0,
    val oisEnabled: Boolean = true,
    val rawDngEnabled: Boolean = false,
    val hdr10VideoEnabled: Boolean = true,
    val prefer4k60: Boolean = true
)

class A52sCamera2Controller(private val context: Context) {
    private val TAG = "A52sCamera2"
    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var jpegReader: ImageReader? = null
    private var rawReader: ImageReader? = null
    private var mediaRecorder: MediaRecorder? = null
    private var activeVideoFile: File? = null
    private var currentLensId: String? = null
    private var currentCharacteristics: CameraCharacteristics? = null
    private var lastCaptureResult: TotalCaptureResult? = null
    private var activeSettings: ManualProSettings = ManualProSettings()
    private var activeZoomRatio: Float = 1.0f
    private var activeRequestTemplate: Int = CameraDevice.TEMPLATE_PREVIEW
    private var activeRecordSurface: Surface? = null

    var onStatusMessage: ((String) -> Unit)? = null
    var onRecordingStateChanged: ((Boolean) -> Unit)? = null

    fun discoverLenses(): List<CameraLensOption> {
        val ids = try {
            manager.cameraIdList
        } catch (_: Exception) {
            return emptyList()
        }
        val list = mutableListOf<CameraLensOption>()
        ids.forEach { id ->
            try {
                val c = manager.getCameraCharacteristics(id)
                val facing = c.get(CameraCharacteristics.LENS_FACING) ?: return@forEach
                val isFront = facing == CameraCharacteristics.LENS_FACING_FRONT
                val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 4.0f
                val level = c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL) ?: -1
                val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
                val hasRaw = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
                val hasHdr10 = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    c.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)?.supportedProfiles?.any {
                        it == DynamicRangeProfiles.HDR10_PLUS || it == DynamicRangeProfiles.HDR10 || it == DynamicRangeProfiles.HLG10
                    } == true
                } else false

                val label = when {
                    isFront -> "Front"
                    focal < 3.0f -> "0.5x"
                    focal > 6.5f -> "2x"
                    else -> "1x"
                }
                list.add(
                    CameraLensOption(
                        cameraId = id,
                        label = label,
                        isFront = isFront,
                        focalMm = focal,
                        isLevel3 = level == CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3,
                        supportsRaw = hasRaw,
                        supportsHdr10 = hasHdr10
                    )
                )
            } catch (_: Exception) {
                // Skip inaccessible auxiliary vendor sensor
            }
        }
        return list.sortedWith(compareBy<CameraLensOption> { it.isFront }.thenBy { it.focalMm })
    }

    fun startBackgroundThread() {
        if (bgThread != null) return
        bgThread = HandlerThread("A52sCamera2Bg").also { it.start() }
        bgHandler = Handler(bgThread!!.looper)
    }

    fun stopBackgroundThread() {
        closeCamera()
        bgThread?.quitSafely()
        try {
            bgThread?.join(400)
        } catch (_: InterruptedException) {
        }
        bgThread = null
        bgHandler = null
    }

    @SuppressLint("MissingPermission")
    fun openCamera(cameraId: String, surfaceTexture: SurfaceTexture, settings: ManualProSettings) {
        startBackgroundThread()
        activeSettings = settings
        closeCamera()
        currentLensId = cameraId

        try {
            val chars = manager.getCameraCharacteristics(cameraId)
            currentCharacteristics = chars
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val previewSize = chooseOptimalSize(
                map?.getOutputSizes(SurfaceTexture::class.java),
                1920,
                1080
            )
            surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
            previewSurface = Surface(surfaceTexture)

            val stillSize = map?.getOutputSizes(ImageFormat.JPEG)
                ?.maxByOrNull { it.width.toLong() * it.height.toLong() }
                ?: Size(1920, 1080)
            jpegReader = ImageReader.newInstance(stillSize.width, stillSize.height, ImageFormat.JPEG, 4)

            val rawSizes = map?.getOutputSizes(ImageFormat.RAW_SENSOR)
            if (settings.rawDngEnabled && !rawSizes.isNullOrEmpty()) {
                val rs = rawSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }!!
                rawReader = ImageReader.newInstance(rs.width, rs.height, ImageFormat.RAW_SENSOR, 2)
            }

            manager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(device: CameraDevice) {
                        cameraDevice = device
                        createPreviewSession()
                    }

                    override fun onDisconnected(device: CameraDevice) {
                        device.close()
                        cameraDevice = null
                    }

                    override fun onError(device: CameraDevice, error: Int) {
                        Log.e(TAG, "Camera2 error $error on sensor $cameraId")
                        device.close()
                        cameraDevice = null
                        onStatusMessage?.invoke("Camera sensor error ($error)")
                    }
                },
                bgHandler
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open camera $cameraId", e)
            onStatusMessage?.invoke("Unable to open camera sensor: ${e.message}")
        }
    }

    private fun createPreviewSession() {
        val device = cameraDevice ?: return
        val pSurf = previewSurface ?: return
        val jSurf = jpegReader?.surface ?: return
        val surfaces = buildList {
            add(pSurf)
            add(jSurf)
            rawReader?.surface?.let { add(it) }
        }

        try {
            val callback = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (cameraDevice == null) return
                    captureSession = session
                    updateRepeatingPreview(activeSettings)
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    onStatusMessage?.invoke("Camera2 session configuration failed")
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val outputConfigs = surfaces.map { OutputConfiguration(it) }
                val config = SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    outputConfigs,
                    Executors.newSingleThreadExecutor(),
                    callback
                )
                device.createCaptureSession(config)
            } else {
                @Suppress("DEPRECATION")
                device.createCaptureSession(surfaces, callback, bgHandler)
            }
        } catch (e: Exception) {
            Log.e(TAG, "createPreviewSession failed", e)
        }
    }

    fun updateRepeatingPreview(settings: ManualProSettings) {
        activeSettings = settings
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val pSurf = previewSurface ?: return

        try {
            val req = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(pSurf)
                applyProControls(this, settings)
            }
            session.setRepeatingRequest(
                req.build(),
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult
                    ) {
                        lastCaptureResult = result
                    }
                },
                bgHandler
            )
        } catch (e: Exception) {
            Log.w(TAG, "updateRepeatingPreview error", e)
        }
    }

    fun setZoomRatio(ratio: Float) {
        activeZoomRatio = ratio.coerceIn(0.5f, 10.0f)
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val pSurf = previewSurface ?: return
        try {
            val req = device.createCaptureRequest(activeRequestTemplate).apply {
                addTarget(pSurf)
                activeRecordSurface?.let { addTarget(it) }
                applyZoomToBuilder(this, activeZoomRatio)
                if (activeRequestTemplate == CameraDevice.TEMPLATE_PREVIEW) {
                    applyProControls(this, activeSettings)
                }
            }
            session.setRepeatingRequest(req.build(), null, bgHandler)
        } catch (e: Exception) {
            Log.w(TAG, "setZoomRatio error: ${e.message}")
        }
    }

    fun triggerFocusAt(nx: Float, ny: Float) {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val pSurf = previewSurface ?: return
        val chars = currentCharacteristics ?: return
        val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return

        val cx = (nx.coerceIn(0f, 1f) * activeArray.width()).toInt()
        val cy = (ny.coerceIn(0f, 1f) * activeArray.height()).toInt()
        val boxW = (activeArray.width() * 0.12f).toInt().coerceAtLeast(32)
        val boxH = (activeArray.height() * 0.12f).toInt().coerceAtLeast(32)
        val left = (cx - boxW / 2).coerceIn(0, activeArray.width() - boxW)
        val top = (cy - boxH / 2).coerceIn(0, activeArray.height() - boxH)
        val rect = android.graphics.Rect(left, top, left + boxW, top + boxH)
        val meter = arrayOf(android.hardware.camera2.params.MeteringRectangle(rect, 1000))

        try {
            val req = device.createCaptureRequest(activeRequestTemplate).apply {
                addTarget(pSurf)
                activeRecordSurface?.let { addTarget(it) }
                applyZoomToBuilder(this, activeZoomRatio)
                set(CaptureRequest.CONTROL_AF_REGIONS, meter)
                set(CaptureRequest.CONTROL_AE_REGIONS, meter)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
            }
            session.capture(req.build(), null, bgHandler)
        } catch (e: Exception) {
            Log.w(TAG, "triggerFocusAt error: ${e.message}")
        }
    }

    private fun applyZoomToBuilder(builder: CaptureRequest.Builder, zoom: Float) {
        val chars = currentCharacteristics ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val range = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (range != null) {
                builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom.coerceIn(range.lower, range.upper))
                return
            }
        }
        val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val maxDigital = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 4.0f
        val safeZoom = zoom.coerceIn(1.0f, maxDigital)
        val cropW = (activeArray.width() / safeZoom).toInt()
        val cropH = (activeArray.height() / safeZoom).toInt()
        val dx = (activeArray.width() - cropW) / 2
        val dy = (activeArray.height() - cropH) / 2
        builder.set(
            CaptureRequest.SCALER_CROP_REGION,
            android.graphics.Rect(dx, dy, dx + cropW, dy + cropH)
        )
    }

    private fun applyProControls(builder: CaptureRequest.Builder, settings: ManualProSettings) {
        val chars = currentCharacteristics ?: return
        applyZoomToBuilder(builder, activeZoomRatio)
        // Edge & Noise Reduction maxed for quality pipeline
        builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
        builder.set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY)
        builder.set(CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE, CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY)

        val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
        if (oisModes?.contains(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON) == true) {
            builder.set(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                if (settings.oisEnabled) CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                else CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF
            )
        }

        if (settings.isoAuto && settings.shutterAuto) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            val compRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            if (compRange != null) {
                builder.set(
                    CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,
                    settings.evStep.coerceIn(compRange.lower, compRange.upper)
                )
            }
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            val isoRange: Range<Int>? = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val expRange: Range<Long>? = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            if (isoRange != null) {
                builder.set(CaptureRequest.SENSOR_SENSITIVITY, settings.iso.coerceIn(isoRange.lower, isoRange.upper))
            }
            if (expRange != null) {
                builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, settings.shutterNs.coerceIn(expRange.lower, expRange.upper))
            }
        }

        if (settings.focusAuto) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        } else {
            val minFocus = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 10f
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, settings.focusDiopter.coerceIn(0f, minFocus))
        }

        if (settings.wbAuto) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
        } else {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, kelvinToRggb(settings.wbKelvin))
        }
    }

    suspend fun captureSingleBitmap(saveRawDng: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        val device = cameraDevice ?: return@withContext null
        val session = captureSession ?: return@withContext null
        val reader = jpegReader ?: return@withContext null
        val chars = currentCharacteristics

        suspendCancellableCoroutine { cont ->
            var resumed = false
            reader.setOnImageAvailableListener({ r ->
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                val bmp = imageJpegToBitmap(img)
                img.close()
                if (!resumed) {
                    resumed = true
                    cont.resume(bmp)
                }
            }, bgHandler)

            if (saveRawDng && rawReader != null && chars != null) {
                rawReader!!.setOnImageAvailableListener({ r ->
                    val rawImg = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                    val result = lastCaptureResult
                    if (result != null) {
                        try {
                            val dng = DngCreator(chars, result)
                            val bos = ByteArrayOutputStream()
                            dng.writeImage(bos, rawImg)
                            MediaStoreHelper.saveRawDng(context, bos.toByteArray(), "A52s_RAW_${System.currentTimeMillis()}.dng")
                            dng.close()
                        } catch (e: Exception) {
                            Log.w(TAG, "DNG write failed", e)
                        }
                    }
                    rawImg.close()
                }, bgHandler)
            }

            try {
                val req = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(reader.surface)
                    if (saveRawDng && rawReader != null) addTarget(rawReader!!.surface)
                    set(CaptureRequest.JPEG_QUALITY, 100.toByte())
                    set(CaptureRequest.JPEG_ORIENTATION, computeJpegOrientation(chars))
                    applyProControls(this, activeSettings)
                }
                session.capture(
                    req.build(),
                    object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureFailed(s: CameraCaptureSession, r: CaptureRequest, f: CaptureFailure) {
                            if (!resumed) {
                                resumed = true
                                cont.resume(null)
                            }
                        }
                    },
                    bgHandler
                )
            } catch (e: Exception) {
                if (!resumed) {
                    resumed = true
                    cont.resume(null)
                }
            }
        }
    }

    suspend fun captureHdrBurst(frameCount: Int = 3): List<Bitmap> = withContext(Dispatchers.IO) {
        val device = cameraDevice ?: return@withContext emptyList()
        val session = captureSession ?: return@withContext emptyList()
        val reader = jpegReader ?: return@withContext emptyList()
        val chars = currentCharacteristics
        val compRange = chars?.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val evStops = when {
            compRange == null -> List(frameCount) { 0 }
            frameCount == 3 -> listOf(
                (-6).coerceIn(compRange.lower, compRange.upper),
                0,
                6.coerceIn(compRange.lower, compRange.upper)
            )
            else -> List(frameCount) { 0 }
        }

        suspendCancellableCoroutine { cont ->
            val collected = mutableListOf<Bitmap>()
            reader.setOnImageAvailableListener({ r ->
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                imageJpegToBitmap(img)?.let { collected.add(it) }
                img.close()
                if (collected.size >= evStops.size && cont.isActive) {
                    cont.resume(collected.toList())
                }
            }, bgHandler)

            try {
                val requests = evStops.map { ev ->
                    device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                        addTarget(reader.surface)
                        applyZoomToBuilder(this, activeZoomRatio)
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                        set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, ev)
                        set(CaptureRequest.JPEG_QUALITY, 98.toByte())
                        set(CaptureRequest.JPEG_ORIENTATION, computeJpegOrientation(chars))
                        set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_MINIMAL)
                        set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_OFF)
                    }.build()
                }
                session.captureBurst(requests, null, bgHandler)
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(emptyList())
            }
        }
    }

    /**
     * Long-exposure Night / Astro multi-frame light-gathering burst.
     * Uses each sensor's real max exposure capability (up to targetSeconds) and captures
     * multiple frames so MFNR + Hot-Pixel Killer + Dehaze reveals clean deep shadows.
     */
    suspend fun captureLongExposureNightBurst(
        frameCount: Int,
        targetTotalSeconds: Float,
        onFrameProgress: (Float) -> Unit
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val device = cameraDevice ?: return@withContext emptyList()
        val session = captureSession ?: return@withContext emptyList()
        val reader = jpegReader ?: return@withContext emptyList()
        val chars = currentCharacteristics ?: return@withContext emptyList()

        val expRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val perFrameNs = if (targetTotalSeconds > 0f && expRange != null) {
            ((targetTotalSeconds * 1_000_000_000f) / frameCount.coerceAtLeast(1))
                .toLong()
                .coerceIn(expRange.lower, expRange.upper)
        } else null

        suspendCancellableCoroutine { cont ->
            val collected = mutableListOf<Bitmap>()
            reader.setOnImageAvailableListener({ r ->
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                imageJpegToBitmap(img)?.let { collected.add(it) }
                img.close()
                onFrameProgress((collected.size.toFloat() / frameCount.toFloat()).coerceIn(0f, 1f))
                if (collected.size >= frameCount && cont.isActive) {
                    cont.resume(collected.toList())
                }
            }, bgHandler)

            try {
                val requests = (0 until frameCount).map {
                    device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                        addTarget(reader.surface)
                        applyZoomToBuilder(this, activeZoomRatio)
                        set(CaptureRequest.JPEG_QUALITY, 100.toByte())
                        set(CaptureRequest.JPEG_ORIENTATION, computeJpegOrientation(chars))
                        if (perFrameNs != null && isoRange != null) {
                            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                            set(CaptureRequest.SENSOR_EXPOSURE_TIME, perFrameNs)
                            // Lower ISO when shutter is long to preserve pure SNR & highlight range
                            val idealIso = when {
                                targetTotalSeconds >= 10f -> 200
                                targetTotalSeconds >= 4f -> 400
                                else -> 800
                            }
                            set(CaptureRequest.SENSOR_SENSITIVITY, idealIso.coerceIn(isoRange.lower, isoRange.upper))
                        } else {
                            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                        }
                        set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_MINIMAL)
                        set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_OFF)
                    }.build()
                }
                session.captureBurst(requests, null, bgHandler)
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(emptyList())
            }
        }
    }

    fun startVideoRecording(
        prefer4k60: Boolean,
        hdr10: Boolean,
        targetFpsOverride: Int? = null,
        captureRateMultiplier: Double? = null
    ): Boolean {
        val device = cameraDevice ?: return false
        val pSurf = previewSurface ?: return false
        val chars = currentCharacteristics ?: return false
        return try {
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val recSizes = map?.getOutputSizes(MediaRecorder::class.java)
            val isSlowMo = (targetFpsOverride ?: 0) >= 120
            val targetSize = when {
                isSlowMo -> recSizes?.firstOrNull { it.width == 1920 && it.height == 1080 }
                    ?: recSizes?.firstOrNull { it.width == 1280 && it.height == 720 }
                    ?: chooseOptimalSize(recSizes, 1280, 720)
                prefer4k60 -> recSizes?.firstOrNull { it.width == 3840 && it.height == 2160 }
                    ?: recSizes?.firstOrNull { it.width == 1920 && it.height == 1080 }
                    ?: chooseOptimalSize(recSizes, 1920, 1080)
                else -> recSizes?.firstOrNull { it.width == 1920 && it.height == 1080 }
                    ?: chooseOptimalSize(recSizes, 1280, 720)
            }

            val prefix = when {
                isSlowMo -> "A52s_SLOMO"
                captureRateMultiplier != null -> "A52s_HYPER"
                else -> "A52s_4K"
            }
            val outFile = File(context.cacheDir, "${prefix}_${System.currentTimeMillis()}.mp4")
            activeVideoFile = outFile

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
            mediaRecorder = recorder
            val isHyperlapse = captureRateMultiplier != null
            if (!isHyperlapse) {
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            }
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setOutputFile(outFile.absolutePath)
            recorder.setVideoEncodingBitRate(if (targetSize.width >= 3840) 64_000_000 else if (isSlowMo) 48_000_000 else 28_000_000)

            val maxFps = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.maxOfOrNull { it.upper } ?: 30
            val fps = when {
                targetFpsOverride != null -> targetFpsOverride.coerceAtMost(maxFps.coerceAtLeast(30))
                prefer4k60 && maxFps >= 60 -> 60
                else -> 30
            }
            recorder.setVideoFrameRate(fps)
            if (isHyperlapse) {
                recorder.setCaptureRate(captureRateMultiplier!!.coerceIn(0.5, 30.0))
            }
            recorder.setVideoSize(targetSize.width, targetSize.height)
            recorder.setVideoEncoder(if (hdr10 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaRecorder.VideoEncoder.HEVC else MediaRecorder.VideoEncoder.H264)
            if (!isHyperlapse) {
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioEncodingBitRate(192_000)
                recorder.setAudioSamplingRate(48_000)
            }
            recorder.setOrientationHint(computeJpegOrientation(chars))
            recorder.prepare()

            val recSurface = recorder.surface
            activeRecordSurface = recSurface
            activeRequestTemplate = CameraDevice.TEMPLATE_RECORD
            val callback = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    captureSession = session
                    try {
                        val req = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                            addTarget(pSurf)
                            addTarget(recSurface)
                            applyZoomToBuilder(this, activeZoomRatio)
                            set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(fps.coerceAtMost(maxFps), fps.coerceAtMost(maxFps)))
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                        }
                        session.setRepeatingRequest(req.build(), null, bgHandler)
                        recorder.start()
                        onRecordingStateChanged?.invoke(true)
                        onStatusMessage?.invoke("Recording ${targetSize.width}×${targetSize.height} @ ${fps}fps${if (hdr10) " HEVC" else ""}")
                    } catch (e: Exception) {
                        onStatusMessage?.invoke("Record start failed: ${e.message}")
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    onStatusMessage?.invoke("Video session config failed")
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val cfg = SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    listOf(OutputConfiguration(pSurf), OutputConfiguration(recSurface)),
                    Executors.newSingleThreadExecutor(),
                    callback
                )
                device.createCaptureSession(cfg)
            } else {
                @Suppress("DEPRECATION")
                device.createCaptureSession(listOf(pSurf, recSurface), callback, bgHandler)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "startVideoRecording failed", e)
            onStatusMessage?.invoke("Video record unavailable: ${e.message}")
            mediaRecorder?.release()
            mediaRecorder = null
            false
        }
    }

    fun stopVideoRecording(): Uri? {
        val recorder = mediaRecorder ?: return null
        val file = activeVideoFile
        activeRecordSurface = null
        activeRequestTemplate = CameraDevice.TEMPLATE_PREVIEW
        return try {
            recorder.stop()
            recorder.reset()
            recorder.release()
            mediaRecorder = null
            onRecordingStateChanged?.invoke(false)
            createPreviewSession()
            if (file != null && file.exists()) {
                MediaStoreHelper.saveVideoFile(context, file, "A52s_4K_${System.currentTimeMillis()}.mp4")
            } else null
        } catch (e: Exception) {
            Log.w(TAG, "stopVideoRecording error", e)
            recorder.release()
            mediaRecorder = null
            onRecordingStateChanged?.invoke(false)
            createPreviewSession()
            null
        }
    }

    fun closeCamera() {
        try {
            mediaRecorder?.release()
        } catch (_: Exception) {
        }
        mediaRecorder = null
        try {
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null
        try {
            cameraDevice?.close()
        } catch (_: Exception) {
        }
        cameraDevice = null
        jpegReader?.close()
        jpegReader = null
        rawReader?.close()
        rawReader = null
        previewSurface?.release()
        previewSurface = null
    }

    private fun imageJpegToBitmap(image: Image): Bitmap? {
        return try {
            val buffer = image.planes[0].buffer
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    private fun computeJpegOrientation(chars: CameraCharacteristics?): Int {
        if (chars == null) return 90
        val displayManager = context.getSystemService(DisplayManager::class.java)
        val rotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        val deviceDeg = when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        val sensorDeg = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK
        return if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
            (sensorDeg + deviceDeg) % 360
        } else {
            (sensorDeg - deviceDeg + 360) % 360
        }
    }

    private fun kelvinToRggb(kelvin: Int): RggbChannelVector {
        val temp = (kelvin.coerceIn(2300, 7500) / 100f)
        val r = if (temp <= 66f) 1.0f else (1.292936f * Math.pow((temp - 60f).toDouble(), -0.1332).toFloat())
        val g = if (temp <= 66f) (0.390081f * kotlin.math.ln(temp) - 0.631841f) else (1.129891f * Math.pow((temp - 60f).toDouble(), -0.0755).toFloat())
        val b = if (temp >= 66f) 1.0f else if (temp <= 19f) 0.1f else (0.543207f * kotlin.math.ln(temp - 10f) - 1.196254f)
        val rGain = (1.55f / r.coerceIn(0.4f, 1.8f)).coerceIn(1.0f, 3.0f)
        val gGain = (1.0f / g.coerceIn(0.5f, 1.6f)).coerceIn(0.9f, 1.8f)
        val bGain = (1.55f / b.coerceIn(0.4f, 1.8f)).coerceIn(1.0f, 3.2f)
        return RggbChannelVector(rGain, gGain, gGain, bGain)
    }

    private fun chooseOptimalSize(sizes: Array<out Size>?, targetW: Int, targetH: Int): Size {
        if (sizes.isNullOrEmpty()) return Size(1280, 720)
        return sizes.minByOrNull {
            kotlin.math.abs(it.width - targetW) + kotlin.math.abs(it.height - targetH)
        } ?: sizes.first()
    }
}
