package com.example.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import com.example.isp.IspPipelineConfig
import com.example.isp.NativeIspBridge
import com.example.media.MediaStoreHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

data class VideoMetadataInfo(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val frameRate: Int,
    val bitrateMbps: Float,
    val mimeType: String,
    val isHdrCandidate: Boolean
)

object OfflineVideoProcessor {

    suspend fun inspectVideo(context: Context, uri: Uri): VideoMetadataInfo = withContext(Dispatchers.IO) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
            val br = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L) / 1_000_000f
            val mime = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty().ifBlank { "video/avc" }
            val fps = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()?.toInt() ?: 30
            VideoMetadataInfo(
                durationMs = dur,
                width = w,
                height = h,
                frameRate = fps,
                bitrateMbps = br,
                mimeType = mime,
                isHdrCandidate = mime.contains("hevc", ignoreCase = true) || w >= 3840
            )
        } catch (_: Exception) {
            VideoMetadataInfo(0L, 1920, 1080, 30, 0f, "video/mp4", false)
        } finally {
            mmr.release()
        }
    }

    suspend fun extractFrame(context: Context, uri: Uri, timeMs: Long): Bitmap? = withContext(Dispatchers.IO) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            mmr.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Exception) {
            null
        } finally {
            mmr.release()
        }
    }

    suspend fun gradePreviewFrame(frame: Bitmap, config: IspPipelineConfig): Bitmap {
        return NativeIspBridge.processBitmap(frame, config.copy(enableUpscale = false)).bitmap
    }

    /**
     * Real zero-cloud offline video trimmer & MP4 remuxer using Android MediaExtractor + MediaMuxer.
     * Preserves original HDR10+/HEVC 10-bit track metadata losslessly when trimming without re-encoding.
     */
    suspend fun trimAndExportOffline(
        context: Context,
        inputUri: Uri,
        startMs: Long,
        endMs: Long,
        onProgress: (Float) -> Unit
    ): Uri? = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        val tempOut = File(context.cacheDir, "A52s_Export_${System.currentTimeMillis()}.mp4")
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, inputUri, null)
            muxer = MediaMuxer(tempOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val trackIndexMap = mutableMapOf<Int, Int>()
            var maxBufferSize = 1024 * 1024
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    trackIndexMap[i] = muxer.addTrack(format)
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }
            if (trackIndexMap.isEmpty()) return@withContext null

            muxer.start()
            val startUs = (startMs * 1000L).coerceAtLeast(0L)
            val endUs = (endMs * 1000L).coerceAtLeast(startUs + 500_000L)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val buffer = ByteBuffer.allocate(maxBufferSize)
            val info = MediaCodec.BufferInfo()
            val spanUs = (endUs - startUs).coerceAtLeast(1L)

            while (true) {
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                val sampleTime = extractor.sampleTime
                if (sampleTime > endUs) break
                if (sampleTime >= startUs) {
                    val trackIdx = extractor.sampleTrackIndex
                    val dstIdx = trackIndexMap[trackIdx]
                    if (dstIdx != null) {
                        info.offset = 0
                        info.size = sampleSize
                        info.presentationTimeUs = (sampleTime - startUs).coerceAtLeast(0L)
                        info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_SYNC_FRAME
                        } else {
                            0
                        }
                        muxer.writeSampleData(dstIdx, buffer, info)
                    }
                    onProgress(((sampleTime - startUs).toFloat() / spanUs.toFloat()).coerceIn(0f, 1f))
                }
                extractor.advance()
            }
            muxer.stop()
            muxer.release()
            muxer = null
            onProgress(1f)
            MediaStoreHelper.saveVideoFile(context, tempOut, "A52s_Trim_${System.currentTimeMillis()}.mp4")
        } catch (_: Exception) {
            null
        } finally {
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
            extractor.release()
            tempOut.delete()
        }
    }
}
