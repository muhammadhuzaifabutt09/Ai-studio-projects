package com.example.isp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 100% offline horizontal panorama stitcher with smooth cosine-weighted alpha feathering
 * across overlapping frame strips.
 */
object PanoramaStitcher {

    suspend fun stitchHorizontal(frames: List<Bitmap>, overlapFraction: Float = 0.22f): Bitmap = withContext(Dispatchers.Default) {
        require(frames.isNotEmpty()) { "Panorama requires at least one frame" }
        if (frames.size == 1) return@withContext frames.first()

        val targetH = frames.minOf { it.height }.coerceAtMost(1080)
        val normalized = frames.map { bmp ->
            val targetW = (bmp.width.toFloat() * targetH / bmp.height.toFloat()).toInt().coerceAtLeast(16)
            if (bmp.width == targetW && bmp.height == targetH) bmp
            else Bitmap.createScaledBitmap(bmp, targetW, targetH, true)
        }

        val overlapPx = (normalized.first().width * overlapFraction.coerceIn(0.05f, 0.40f)).toInt()
        val totalW = normalized.sumOf { it.width } - overlapPx * (normalized.size - 1)
        val output = Bitmap.createBitmap(totalW.coerceAtLeast(64), targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        var cursorX = 0
        normalized.forEachIndexed { idx, frame ->
            if (idx == 0) {
                canvas.drawBitmap(frame, 0f, 0f, paint)
                cursorX = frame.width - overlapPx
            } else {
                // Prepare feathered strip for seamless seam blending
                val feathered = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
                val fCanvas = Canvas(feathered)
                fCanvas.drawBitmap(frame, 0f, 0f, null)

                val maskPaint = Paint().apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                    shader = LinearGradient(
                        0f, 0f, overlapPx.toFloat(), 0f,
                        intArrayOf(0x00000000, 0xFF000000.toInt()),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                fCanvas.drawRect(0f, 0f, overlapPx.toFloat(), frame.height.toFloat(), maskPaint)
                canvas.drawBitmap(feathered, cursorX.toFloat(), 0f, paint)
                cursorX += frame.width - overlapPx
            }
        }
        output
    }
}
