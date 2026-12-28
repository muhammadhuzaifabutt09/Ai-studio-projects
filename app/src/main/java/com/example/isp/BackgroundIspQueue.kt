package com.example.isp

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.media.MediaStoreHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class QueueJobStatus {
    QUEUED,
    PROCESSING,
    COMPLETED,
    FAILED
}

data class BackgroundIspJob(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val modeName: String,
    val requestedUpscale: Int,
    val stage: IspStage = IspStage.IDLE,
    val status: QueueJobStatus = QueueJobStatus.QUEUED,
    val progress: Float = 0f,
    val thumbnail: Bitmap? = null,
    val processedPreview: Bitmap? = null,
    val savedUri: Uri? = null,
    val sceneSummary: String? = null,
    val outputDims: String? = null,
    val totalMs: Double? = null,
    val snrGainDb: Float? = null,
    val errorMessage: String? = null
) {
    companion object {
        val QUEUED_STAGE = IspStage.IDLE
    }
}

/**
 * Automatic background computational photography queue running at 100% available CPU cores
 * with zero manual user steps:
 *   Analyze -> Auto-Tune -> MFNR -> HDR10+ Merge -> CIELAB Color Match ->
 *   Local Tone Map -> DSLR Optical Bokeh -> OpenGL ES 3.x -> 2x/4x/8x Upscale -> Save to Gallery.
 */
class BackgroundIspQueue(
    private val context: Context,
    private val onJobFinished: (BackgroundIspJob) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _jobs = MutableStateFlow<List<BackgroundIspJob>>(emptyList())
    val jobs: StateFlow<List<BackgroundIspJob>> = _jobs.asStateFlow()

    val activeCount: Int
        get() = _jobs.value.count { it.status == QueueJobStatus.QUEUED || it.status == QueueJobStatus.PROCESSING }

    fun enqueueSingle(
        bitmap: Bitmap,
        label: String,
        modeName: String,
        upscaleFactor: Int,
        forceBokeh: Boolean = true,
        overrideConfig: IspPipelineConfig? = null
    ) {
        enqueueInternal(listOf(bitmap), label, modeName, upscaleFactor, forceBokeh, overrideConfig)
    }

    fun enqueueBurst(
        frames: List<Bitmap>,
        label: String,
        modeName: String,
        upscaleFactor: Int,
        forceBokeh: Boolean = true,
        overrideConfig: IspPipelineConfig? = null
    ) {
        if (frames.isEmpty()) return
        enqueueInternal(frames, label, modeName, upscaleFactor, forceBokeh, overrideConfig)
    }

    fun enqueuePanorama(
        frames: List<Bitmap>,
        label: String,
        upscaleFactor: Int
    ) {
        if (frames.isEmpty()) return
        val thumb = makeThumb(frames.first())
        val job = BackgroundIspJob(
            label = label,
            modeName = "PANORAMA",
            requestedUpscale = upscaleFactor,
            stage = IspStage.ANALYZE,
            status = QueueJobStatus.PROCESSING,
            progress = 0.08f,
            thumbnail = thumb
        )
        _jobs.update { listOf(job) + it.take(19) }
        scope.launch {
            try {
                val stitched = PanoramaStitcher.stitchHorizontal(frames)
                processAndSave(job.id, listOf(stitched), upscaleFactor, forceBokeh = false, overrideConfig = null)
            } catch (e: Exception) {
                failJob(job.id, e.message ?: "Panorama stitching failed")
            }
        }
    }

    private fun enqueueInternal(
        frames: List<Bitmap>,
        label: String,
        modeName: String,
        upscaleFactor: Int,
        forceBokeh: Boolean,
        overrideConfig: IspPipelineConfig?
    ) {
        val job = BackgroundIspJob(
            label = label,
            modeName = modeName,
            requestedUpscale = upscaleFactor,
            stage = IspStage.ANALYZE,
            status = QueueJobStatus.QUEUED,
            progress = 0.05f,
            thumbnail = makeThumb(frames.first())
        )
        _jobs.update { listOf(job) + it.take(19) }
        scope.launch {
            processAndSave(job.id, frames, upscaleFactor, forceBokeh, overrideConfig)
        }
    }

    private suspend fun processAndSave(
        jobId: String,
        frames: List<Bitmap>,
        upscaleFactor: Int,
        forceBokeh: Boolean,
        overrideConfig: IspPipelineConfig?
    ) {
        try {
            updateJob(jobId) {
                it.copy(status = QueueJobStatus.PROCESSING, stage = IspStage.ANALYZE, progress = 0.10f)
            }
            // Step 1: 100% Offline Scene Analysis & Auto-Maxed Parameter Tuning
            val analysis = SceneAnalyzer.analyze(frames.first())
            val autoCfg = overrideConfig ?: SceneAnalyzer.buildAutoMaxedConfig(
                analysis = analysis,
                preferredUpscale = upscaleFactor,
                forceBokeh = forceBokeh,
                cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(4)
            )
            updateJob(jobId) {
                it.copy(sceneSummary = "${analysis.sceneType.label} • ${analysis.autoSummary}", progress = 0.20f)
            }

            // Step 2: Run full maxed-out pipeline
            val result = if (frames.size > 1) {
                NativeIspBridge.processBurstMerge(frames, autoCfg) { stage ->
                    updateJob(jobId) { it.copy(stage = stage, progress = stageToProgress(stage)) }
                }
            } else {
                NativeIspBridge.processBitmap(frames.first(), autoCfg) { stage ->
                    updateJob(jobId) { it.copy(stage = stage, progress = stageToProgress(stage)) }
                }
            }

            // Step 3: Save directly to Android MediaStore Gallery
            updateJob(jobId) { it.copy(stage = IspStage.SAVING, progress = 0.92f) }
            val filename = "A52s_AUTO_${upscaleFactor}x_${System.currentTimeMillis()}.jpg"
            val savedUri = MediaStoreHelper.saveBitmap(context, result.bitmap, filename)

            val doneJob = updateAndGetJob(jobId) {
                it.copy(
                    status = QueueJobStatus.COMPLETED,
                    stage = IspStage.DONE,
                    progress = 1f,
                    processedPreview = makeThumb(result.bitmap),
                    savedUri = savedUri,
                    outputDims = "${result.bitmap.width}×${result.bitmap.height}",
                    totalMs = result.benchmark.totalMs,
                    snrGainDb = result.benchmark.estimatedSnrGainDb
                )
            }
            if (doneJob != null) onJobFinished(doneJob)
        } catch (e: Exception) {
            failJob(jobId, e.message ?: "Background processing error")
        }
    }

    fun clearCompleted() {
        _jobs.update { list -> list.filter { it.status == QueueJobStatus.QUEUED || it.status == QueueJobStatus.PROCESSING } }
    }

    private fun failJob(jobId: String, msg: String) {
        updateJob(jobId) {
            it.copy(status = QueueJobStatus.FAILED, progress = 0f, errorMessage = msg)
        }
    }

    private fun updateJob(id: String, transform: (BackgroundIspJob) -> BackgroundIspJob) {
        _jobs.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private fun updateAndGetJob(id: String, transform: (BackgroundIspJob) -> BackgroundIspJob): BackgroundIspJob? {
        var found: BackgroundIspJob? = null
        _jobs.update { list ->
            list.map {
                if (it.id == id) {
                    val next = transform(it)
                    found = next
                    next
                } else it
            }
        }
        return found
    }

    private fun stageToProgress(stage: IspStage): Float = when (stage) {
        IspStage.IDLE -> 0.05f
        IspStage.ANALYZE -> 0.14f
        IspStage.NIGHT_ENHANCE -> 0.24f
        IspStage.MFNR -> 0.34f
        IspStage.HDR10 -> 0.46f
        IspStage.COLOR -> 0.58f
        IspStage.LTM -> 0.68f
        IspStage.BOKEH -> 0.76f
        IspStage.GPU -> 0.84f
        IspStage.UPSCALE -> 0.90f
        IspStage.SAVING -> 0.95f
        IspStage.DONE -> 1.0f
    }

    private fun makeThumb(src: Bitmap): Bitmap {
        val maxSide = 220
        val scale = maxSide.toFloat() / maxOf(src.width, src.height).coerceAtLeast(1)
        val w = (src.width * scale).toInt().coerceAtLeast(16)
        val h = (src.height * scale).toInt().coerceAtLeast(16)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }
}
