package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.camera.A52sCamera2Controller
import com.example.camera.CameraLensOption
import com.example.camera.ManualProSettings
import com.example.hardware.A52sHardwareInspector
import com.example.hardware.DeviceHardwareReport
import com.example.isp.BackgroundIspJob
import com.example.isp.BackgroundIspQueue
import com.example.isp.ColorScienceProfile
import com.example.isp.IspPipelineConfig
import com.example.isp.IspStage
import com.example.isp.NativeIspBridge
import com.example.isp.PipelineBenchmark
import com.example.isp.SceneAnalyzer
import com.example.media.MediaStoreHelper
import com.example.video.OfflineVideoProcessor
import com.example.video.VideoMetadataInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppTab(val label: String) {
    CAMERA("Camera"),
    ISP_LAB("ISP Lab"),
    VIDEO("Video"),
    CORE("Core")
}

enum class CaptureMode(val label: String, val isVideo: Boolean = false) {
    AUTO_DSLR("AUTO DSLR", false),
    PRO("PRO", false),
    PORTRAIT("PORTRAIT", false),
    HDR10("HDR10+", false),
    NIGHT("NIGHT", false),
    MACRO("MACRO", false),
    PANORAMA("PANO", false),
    PRO_VIDEO("PRO VID", true),
    VIDEO("4K60", true),
    SLOW_MO("SLOMO", true),
    HYPERLAPSE("HYPER", true)
}

enum class NightExposurePreset(val label: String, val targetSeconds: Float, val frames: Int) {
    AUTO("AUTO", 0f, 7),
    S2("2s", 2f, 5),
    S5("5s", 5f, 7),
    S10("10s", 10f, 9),
    ASTRO("30s", 30f, 15)
}

data class ProCamUiState(
    val activeTab: AppTab = AppTab.CAMERA,
    val captureMode: CaptureMode = CaptureMode.AUTO_DSLR,
    val autoUpscaleFactor: Int = 4, // 2, 4, or 8 — maxed out by default!
    val autoDslrBokeh: Boolean = true,
    val showQueueSheet: Boolean = false,
    val lenses: List<CameraLensOption> = emptyList(),
    val selectedLensId: String? = null,
    val zoomRatio: Float = 1.0f,
    val isSwitchingLens: Boolean = false,
    val nightPreset: NightExposurePreset = NightExposurePreset.AUTO,
    val nightCaptureProgress: Float = 0f,
    val focusPointNorm: Pair<Float, Float>? = null,
    val horizonRollDeg: Float = 0f,
    val manualSettings: ManualProSettings = ManualProSettings(),
    val showGrid: Boolean = true,
    val showHistogram: Boolean = true,
    val showFocusPeaking: Boolean = false,
    val showZebras: Boolean = false,
    val isRecording: Boolean = false,
    val isCapturing: Boolean = false,
    val panoramaBufferCount: Int = 0,
    val lastSavedPhotoUri: Uri? = null,
    val lastSavedVideoUri: Uri? = null,
    val statusBanner: String? = null,

    // Background Auto-Pipeline Queue
    val queueJobs: List<BackgroundIspJob> = emptyList(),

    // ISP Photo Lab
    val ispConfig: IspPipelineConfig = IspPipelineConfig.maxedOut(upscaleFactor = 4),
    val ispOriginalBitmap: Bitmap? = null,
    val ispProcessedBitmap: Bitmap? = null,
    val ispStage: IspStage = IspStage.IDLE,
    val isProcessingIsp: Boolean = false,
    val lastBenchmark: PipelineBenchmark? = null,
    val splitPosition: Float = 0.5f,

    // Video Studio
    val selectedVideoUri: Uri? = null,
    val videoMetadata: VideoMetadataInfo? = null,
    val videoPreviewOriginal: Bitmap? = null,
    val videoPreviewGraded: Bitmap? = null,
    val videoTrimStartMs: Long = 0L,
    val videoTrimEndMs: Long = 0L,
    val videoConfig: IspPipelineConfig = IspPipelineConfig.maxedOut(upscaleFactor = 1).copy(
        enableUpscale = false,
        enableDslrBokeh = false,
        colorProfile = ColorScienceProfile.ZEISS_CINEMA
    ),
    val isExportingVideo: Boolean = false,
    val videoExportProgress: Float = 0f,

    // Hardware core report
    val hardwareReport: DeviceHardwareReport? = null
)

class ProCamViewModel(application: Application) : AndroidViewModel(application) {
    val cameraController = A52sCamera2Controller(application.applicationContext)
    private val backgroundQueue = BackgroundIspQueue(application.applicationContext) { completed ->
        _uiState.update {
            it.copy(
                lastSavedPhotoUri = completed.savedUri ?: it.lastSavedPhotoUri,
                statusBanner = "Auto-saved ${completed.outputDims} (${completed.totalMs?.toInt() ?: 0} ms) to Gallery"
            )
        }
    }

    private val panoramaFrames = mutableListOf<Bitmap>()

    private val _uiState = MutableStateFlow(ProCamUiState())
    val uiState: StateFlow<ProCamUiState> = _uiState.asStateFlow()

    init {
        cameraController.onStatusMessage = { msg ->
            _uiState.update { it.copy(statusBanner = msg) }
        }
        cameraController.onRecordingStateChanged = { rec ->
            _uiState.update { it.copy(isRecording = rec) }
        }
        viewModelScope.launch {
            backgroundQueue.jobs.collect { list ->
                _uiState.update { it.copy(queueJobs = list) }
            }
        }
        refreshHardwareReport()
        loadDefaultSampleImage()
    }

    fun applyLaunchMode(mode: String?) {
        when (mode) {
            "PRO" -> _uiState.update { it.copy(activeTab = AppTab.CAMERA, captureMode = CaptureMode.PRO) }
            "HDR10" -> _uiState.update { it.copy(activeTab = AppTab.CAMERA, captureMode = CaptureMode.HDR10) }
            "VIDEO" -> _uiState.update { it.copy(activeTab = AppTab.CAMERA, captureMode = CaptureMode.VIDEO) }
            "ISP" -> _uiState.update { it.copy(activeTab = AppTab.ISP_LAB) }
        }
    }

    fun selectTab(tab: AppTab) = _uiState.update { it.copy(activeTab = tab) }
    fun selectMode(mode: CaptureMode) {
        if (mode != CaptureMode.PANORAMA) {
            panoramaFrames.clear()
            _uiState.update { it.copy(captureMode = mode, panoramaBufferCount = 0) }
        } else {
            _uiState.update { it.copy(captureMode = mode) }
        }
    }
    fun selectLens(lensId: String) {
        val lens = _uiState.value.lenses.firstOrNull { it.cameraId == lensId }
        val defaultZoom = if (lens != null && !lens.isFront && lens.focalMm < 3.0f) 0.5f else 1.0f
        triggerLensTransition(lensId, defaultZoom)
    }

    /**
     * Smooth unified zoom across both photo & video.
     * When idle (not actively recording), automatically swaps between the physical Ultrawide
     * and Main rear sensors at 0.9x so every optical lens delivers maxed sensor detail.
     */
    fun setZoomRatio(ratio: Float) {
        val clamped = ratio.coerceIn(0.5f, 10.0f)
        val state = _uiState.value
        val currentLens = state.lenses.firstOrNull { it.cameraId == state.selectedLensId }

        if (!state.isRecording && currentLens != null && !currentLens.isFront) {
            val rearLenses = state.lenses.filter { !it.isFront }
            val ultrawide = rearLenses.minByOrNull { it.focalMm }?.takeIf { it.focalMm < 3.0f }
            val mainLens = rearLenses.firstOrNull { it.focalMm >= 3.0f } ?: rearLenses.firstOrNull()

            if (clamped < 0.9f && ultrawide != null && currentLens.cameraId != ultrawide.cameraId) {
                cameraController.setZoomRatio(clamped / 0.5f)
                triggerLensTransition(ultrawide.cameraId, clamped)
                return
            } else if (clamped >= 0.9f && mainLens != null && currentLens.cameraId != mainLens.cameraId) {
                cameraController.setZoomRatio(clamped)
                triggerLensTransition(mainLens.cameraId, clamped)
                return
            }
        }

        _uiState.update { it.copy(zoomRatio = clamped) }
        val sensorRatio = if (currentLens != null && !currentLens.isFront && currentLens.focalMm < 3.0f) {
            (clamped / 0.5f).coerceIn(1.0f, 4.0f)
        } else {
            clamped
        }
        cameraController.setZoomRatio(sensorRatio)
    }

    private fun triggerLensTransition(targetLensId: String, targetZoom: Float) {
        _uiState.update { it.copy(isSwitchingLens = true, selectedLensId = targetLensId, zoomRatio = targetZoom) }
        viewModelScope.launch {
            delay(220)
            _uiState.update { it.copy(isSwitchingLens = false) }
        }
    }

    fun setNightPreset(preset: NightExposurePreset) {
        _uiState.update { it.copy(nightPreset = preset) }
    }

    fun triggerFocusAt(nx: Float, ny: Float) {
        val clampedX = nx.coerceIn(0f, 1f)
        val clampedY = ny.coerceIn(0f, 1f)
        cameraController.triggerFocusAt(clampedX, clampedY)
        _uiState.update { it.copy(focusPointNorm = clampedX to clampedY) }
        viewModelScope.launch {
            delay(1400)
            _uiState.update { st ->
                if (st.focusPointNorm == (clampedX to clampedY)) st.copy(focusPointNorm = null) else st
            }
        }
    }

    fun updateHorizonRoll(deg: Float) {
        _uiState.update { it.copy(horizonRollDeg = deg) }
    }

    fun setAutoUpscaleFactor(factor: Int) = _uiState.update {
        it.copy(
            autoUpscaleFactor = factor.coerceIn(2, 8),
            ispConfig = it.ispConfig.copy(enableUpscale = true, upscaleFactor = factor.coerceIn(2, 8))
        )
    }
    fun toggleAutoDslrBokeh() = _uiState.update {
        val next = !it.autoDslrBokeh
        it.copy(autoDslrBokeh = next, ispConfig = it.ispConfig.copy(enableDslrBokeh = next))
    }
    fun setQueueSheetVisible(visible: Boolean) = _uiState.update { it.copy(showQueueSheet = visible) }
    fun clearCompletedQueueJobs() = backgroundQueue.clearCompleted()

    fun updateManualSettings(transform: (ManualProSettings) -> ManualProSettings) {
        _uiState.update {
            val next = transform(it.manualSettings)
            cameraController.updateRepeatingPreview(next)
            it.copy(manualSettings = next)
        }
    }

    fun toggleGrid() = _uiState.update { it.copy(showGrid = !it.showGrid) }
    fun toggleHistogram() = _uiState.update { it.copy(showHistogram = !it.showHistogram) }
    fun toggleFocusPeaking() = _uiState.update { it.copy(showFocusPeaking = !it.showFocusPeaking) }
    fun toggleZebras() = _uiState.update { it.copy(showZebras = !it.showZebras) }
    fun clearStatusBanner() = _uiState.update { it.copy(statusBanner = null) }

    fun refreshHardwareReport() {
        viewModelScope.launch(Dispatchers.Default) {
            val ctx = getApplication<Application>().applicationContext
            val report = A52sHardwareInspector.inspect(ctx)
            val lenses = cameraController.discoverLenses()
            _uiState.update {
                it.copy(
                    hardwareReport = report,
                    lenses = lenses,
                    selectedLensId = it.selectedLensId ?: lenses.firstOrNull { l -> !l.isFront }?.cameraId ?: lenses.firstOrNull()?.cameraId
                )
            }
        }
    }

    private fun loadDefaultSampleImage() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>().applicationContext
            val bmp = BitmapFactory.decodeResource(ctx.resources, R.drawable.img_sample_hdr_scene)
            if (bmp != null) {
                val working = Bitmap.createScaledBitmap(bmp, 960, (960 * bmp.height / bmp.width).coerceAtLeast(16), true)
                _uiState.update {
                    it.copy(ispOriginalBitmap = working, videoPreviewOriginal = working)
                }
            }
        }
    }

    /**
     * Triggers capture and immediately hands off raw/burst frames to the 100%-CPU background queue
     * so every shot is auto-analyzed, auto-edited, DSLR-enhanced, upscaled (2x/4x/8x), sharpened,
     * and saved directly to Gallery with zero manual work.
     */
    fun triggerShutter() {
        val state = _uiState.value
        if (state.captureMode.isVideo) {
            if (state.isRecording) {
                val savedUri = cameraController.stopVideoRecording()
                _uiState.update {
                    it.copy(
                        lastSavedVideoUri = savedUri ?: it.lastSavedVideoUri,
                        selectedVideoUri = savedUri ?: it.selectedVideoUri,
                        statusBanner = if (savedUri != null) "Video saved offline to Movies/A52sProCam" else "Recording stopped"
                    )
                }
                if (savedUri != null) loadVideoFromUri(savedUri)
            } else {
                val started = when (state.captureMode) {
                    CaptureMode.SLOW_MO -> cameraController.startVideoRecording(prefer4k60 = false, hdr10 = state.manualSettings.hdr10VideoEnabled, targetFpsOverride = 120)
                    CaptureMode.HYPERLAPSE -> cameraController.startVideoRecording(prefer4k60 = true, hdr10 = false, targetFpsOverride = 30, captureRateMultiplier = 4.0)
                    else -> cameraController.startVideoRecording(prefer4k60 = state.manualSettings.prefer4k60, hdr10 = state.manualSettings.hdr10VideoEnabled)
                }
                if (!started) {
                    _uiState.update { it.copy(statusBanner = "Open a physical camera stream to record ${state.captureMode.label}") }
                }
            }
            return
        }

        if (state.isCapturing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCapturing = true) }
            when (state.captureMode) {
                CaptureMode.PANORAMA -> {
                    val bmp = cameraController.captureSingleBitmap(false)
                    if (bmp != null) {
                        panoramaFrames.add(bmp)
                        _uiState.update {
                            it.copy(
                                isCapturing = false,
                                panoramaBufferCount = panoramaFrames.size,
                                statusBanner = "Panorama frame ${panoramaFrames.size} captured — tap Finish to stitch"
                            )
                        }
                    } else {
                        _uiState.update { it.copy(isCapturing = false, statusBanner = "No live camera frame available") }
                    }
                }
                CaptureMode.NIGHT -> {
                    val preset = state.nightPreset
                    _uiState.update {
                        it.copy(
                            nightCaptureProgress = 0.02f,
                            statusBanner = "Capturing ${preset.label} Night stack (${preset.frames} frames) — hold steady"
                        )
                    }
                    val burst = cameraController.captureLongExposureNightBurst(
                        frameCount = preset.frames,
                        targetTotalSeconds = preset.targetSeconds
                    ) { progress ->
                        _uiState.update { it.copy(nightCaptureProgress = progress) }
                    }
                    _uiState.update { it.copy(isCapturing = false, nightCaptureProgress = 0f) }
                    if (burst.isNotEmpty()) {
                        val nightCfg = IspPipelineConfig.maxedOut(upscaleFactor = state.autoUpscaleFactor).copy(
                            enableNightEnhancer = true,
                            dehazeStrength = 0.65f,
                            nightBoost = 0.78f,
                            hdrStrength = 0.96f,
                            mfnrStrength = 0.98f,
                            shadowLift = 0.72f,
                            highlightRecovery = 0.80f,
                            sharpenStrength = 0.62f,
                            bokehStrength = if (state.autoDslrBokeh) 0.35f else 0f,
                            enableDslrBokeh = state.autoDslrBokeh,
                            colorProfile = ColorScienceProfile.DSLR_NATURAL
                        )
                        backgroundQueue.enqueueBurst(
                            frames = burst,
                            label = "NIGHT ${preset.label} (${burst.size}f)",
                            modeName = state.captureMode.label,
                            upscaleFactor = state.autoUpscaleFactor,
                            forceBokeh = state.autoDslrBokeh,
                            overrideConfig = nightCfg
                        )
                        _uiState.update {
                            it.copy(statusBanner = "Queued ${preset.label} Night stack (${burst.size}f → dehaze + MFNR + ${state.autoUpscaleFactor}x)")
                        }
                    } else {
                        _uiState.update {
                            it.copy(statusBanner = "No live camera stream — tap Queue > Auto-Run Sample to test Night pipeline")
                        }
                    }
                }
                CaptureMode.HDR10 -> {
                    val burst = cameraController.captureHdrBurst(3)
                    _uiState.update { it.copy(isCapturing = false) }
                    if (burst.isNotEmpty()) {
                        backgroundQueue.enqueueBurst(
                            frames = burst,
                            label = "HDR10+ ${burst.size}x Burst",
                            modeName = state.captureMode.label,
                            upscaleFactor = state.autoUpscaleFactor,
                            forceBokeh = state.autoDslrBokeh
                        )
                        _uiState.update { it.copy(statusBanner = "Queued HDR10+ (${state.autoUpscaleFactor}x auto-pipeline running in background)") }
                    } else {
                        _uiState.update { it.copy(statusBanner = "No live camera stream — tap Queue > Auto-Run Sample to test pipeline") }
                    }
                }
                else -> {
                    val bmp = cameraController.captureSingleBitmap(state.manualSettings.rawDngEnabled)
                    _uiState.update { it.copy(isCapturing = false) }
                    if (bmp != null) {
                        val forceBokeh = when (state.captureMode) {
                            CaptureMode.PORTRAIT, CaptureMode.MACRO -> true
                            CaptureMode.AUTO_DSLR -> state.autoDslrBokeh
                            else -> false
                        }
                        backgroundQueue.enqueueSingle(
                            bitmap = bmp,
                            label = "${state.captureMode.label} Shot",
                            modeName = state.captureMode.label,
                            upscaleFactor = state.autoUpscaleFactor,
                            forceBokeh = forceBokeh
                        )
                        _uiState.update { it.copy(statusBanner = "Queued! Auto-analyzing, enhancing & upscaling ${state.autoUpscaleFactor}x in background") }
                    } else {
                        _uiState.update { it.copy(statusBanner = "No live camera stream — open Queue to auto-run sample shot") }
                    }
                }
            }
        }
    }

    fun finishPanoramaAndStitch() {
        if (panoramaFrames.isEmpty()) return
        val copy = panoramaFrames.toList()
        panoramaFrames.clear()
        _uiState.update { it.copy(panoramaBufferCount = 0, statusBanner = "Stitching ${copy.size} panorama frames offline...") }
        backgroundQueue.enqueuePanorama(copy, "Panorama (${copy.size} frames)", _uiState.value.autoUpscaleFactor)
    }

    fun runAutoBackgroundSampleShot() {
        val sample = _uiState.value.ispOriginalBitmap ?: return
        val state = _uiState.value
        backgroundQueue.enqueueSingle(
            bitmap = sample,
            label = "${state.captureMode.label} Auto Job",
            modeName = state.captureMode.label,
            upscaleFactor = state.autoUpscaleFactor,
            forceBokeh = state.autoDslrBokeh
        )
        _uiState.update { it.copy(showQueueSheet = true, statusBanner = "Running full maxed-out ${state.autoUpscaleFactor}x pipeline in background...") }
    }

    fun enqueuePhotoFromPickerAuto(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val ctx = getApplication<Application>().applicationContext
                ctx.contentResolver.openInputStream(uri)?.use { stream ->
                    val decoded = BitmapFactory.decodeStream(stream)
                    if (decoded != null) {
                        val state = _uiState.value
                        backgroundQueue.enqueueSingle(
                            bitmap = decoded,
                            label = "Gallery Auto-Enhance",
                            modeName = state.captureMode.label,
                            upscaleFactor = state.autoUpscaleFactor,
                            forceBokeh = state.autoDslrBokeh
                        )
                        _uiState.update { it.copy(showQueueSheet = true) }
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(statusBanner = "Load error: ${e.message}") }
            }
        }
    }

    fun loadPhotoIntoIspLab(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val ctx = getApplication<Application>().applicationContext
                ctx.contentResolver.openInputStream(uri)?.use { stream ->
                    val decoded = BitmapFactory.decodeStream(stream)
                    if (decoded != null) {
                        val maxDim = 1080
                        val ratio = if (maxOf(decoded.width, decoded.height) > maxDim) {
                            maxDim.toFloat() / maxOf(decoded.width, decoded.height).toFloat()
                        } else 1f
                        val scaled = if (ratio < 1f) {
                            Bitmap.createScaledBitmap(
                                decoded,
                                (decoded.width * ratio).toInt().coerceAtLeast(16),
                                (decoded.height * ratio).toInt().coerceAtLeast(16),
                                true
                            )
                        } else decoded
                        _uiState.update {
                            it.copy(
                                ispOriginalBitmap = scaled,
                                ispProcessedBitmap = null,
                                lastBenchmark = null,
                                statusBanner = "Loaded ${scaled.width}×${scaled.height} into offline ISP Lab"
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(statusBanner = "Failed to load image: ${e.message}") }
            }
        }
    }

    fun updateIspConfig(transform: (IspPipelineConfig) -> IspPipelineConfig) {
        _uiState.update { it.copy(ispConfig = transform(it.ispConfig)) }
    }

    fun autoAnalyzeAndTuneIspLab() {
        val src = _uiState.value.ispOriginalBitmap ?: return
        viewModelScope.launch(Dispatchers.Default) {
            val report = SceneAnalyzer.analyze(src)
            val tuned = SceneAnalyzer.buildAutoMaxedConfig(report, _uiState.value.autoUpscaleFactor, _uiState.value.autoDslrBokeh)
            _uiState.update {
                it.copy(
                    ispConfig = tuned,
                    statusBanner = "Auto-tuned for ${report.sceneType.label} (${tuned.upscaleFactor}x)"
                )
            }
            runIspPipeline()
        }
    }

    fun updateSplitPosition(pos: Float) = _uiState.update { it.copy(splitPosition = pos.coerceIn(0.05f, 0.95f)) }

    fun runIspPipeline() {
        val state = _uiState.value
        val source = state.ispOriginalBitmap ?: return
        if (state.isProcessingIsp) return
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessingIsp = true, ispStage = IspStage.ANALYZE) }
            try {
                val result = NativeIspBridge.processBitmap(source, state.ispConfig) { stage ->
                    _uiState.update { it.copy(ispStage = stage) }
                }
                _uiState.update {
                    it.copy(
                        isProcessingIsp = false,
                        ispProcessedBitmap = result.bitmap,
                        lastBenchmark = result.benchmark,
                        ispStage = IspStage.DONE,
                        statusBanner = "${result.benchmark.backendName} finished in ${result.benchmark.totalMs.toInt()} ms"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isProcessingIsp = false,
                        ispStage = IspStage.IDLE,
                        statusBanner = "ISP error: ${e.message}"
                    )
                }
            }
        }
    }

    fun saveIspResult() {
        val bmp = _uiState.value.ispProcessedBitmap ?: return
        viewModelScope.launch {
            val uri = MediaStoreHelper.saveBitmap(getApplication(), bmp, "A52s_ISP_${System.currentTimeMillis()}.jpg")
            _uiState.update {
                it.copy(
                    lastSavedPhotoUri = uri ?: it.lastSavedPhotoUri,
                    statusBanner = if (uri != null) "Saved ${bmp.width}×${bmp.height} to Pictures/A52sProCam" else "Save failed"
                )
            }
        }
    }

    fun loadVideoFromUri(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>().applicationContext
            val meta = OfflineVideoProcessor.inspectVideo(ctx, uri)
            val frame = OfflineVideoProcessor.extractFrame(ctx, uri, (meta.durationMs / 4L).coerceAtLeast(0L))
            _uiState.update {
                it.copy(
                    selectedVideoUri = uri,
                    videoMetadata = meta,
                    videoPreviewOriginal = frame ?: it.videoPreviewOriginal,
                    videoPreviewGraded = null,
                    videoTrimStartMs = 0L,
                    videoTrimEndMs = meta.durationMs.coerceAtLeast(1000L),
                    statusBanner = "Loaded ${meta.width}×${meta.height} video (${meta.mimeType})"
                )
            }
        }
    }

    fun updateVideoConfig(transform: (IspPipelineConfig) -> IspPipelineConfig) {
        _uiState.update { it.copy(videoConfig = transform(it.videoConfig)) }
    }

    fun updateVideoTrim(startMs: Long, endMs: Long) {
        _uiState.update { it.copy(videoTrimStartMs = startMs, videoTrimEndMs = endMs.coerceAtLeast(startMs + 500L)) }
    }

    fun previewVideoGrade() {
        val frame = _uiState.value.videoPreviewOriginal ?: return
        val cfg = _uiState.value.videoConfig
        viewModelScope.launch {
            val graded = OfflineVideoProcessor.gradePreviewFrame(frame, cfg)
            _uiState.update {
                it.copy(
                    videoPreviewGraded = graded,
                    statusBanner = "Video frame preview graded with ${cfg.colorProfile.label}"
                )
            }
        }
    }

    fun exportTrimmedVideo() {
        val uri = _uiState.value.selectedVideoUri ?: run {
            _uiState.update { it.copy(statusBanner = "Pick a video first using the Photo Picker") }
            return
        }
        val startMs = _uiState.value.videoTrimStartMs
        val endMs = _uiState.value.videoTrimEndMs
        viewModelScope.launch {
            _uiState.update { it.copy(isExportingVideo = true, videoExportProgress = 0f) }
            val out = OfflineVideoProcessor.trimAndExportOffline(
                context = getApplication(),
                inputUri = uri,
                startMs = startMs,
                endMs = endMs,
                onProgress = { p -> _uiState.update { it.copy(videoExportProgress = p) } }
            )
            _uiState.update {
                it.copy(
                    isExportingVideo = false,
                    lastSavedVideoUri = out ?: it.lastSavedVideoUri,
                    statusBanner = if (out != null) "Lossless HDR MP4 saved offline to Movies/A52sProCam" else "Export failed — check video codec"
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        cameraController.stopBackgroundThread()
    }
}
