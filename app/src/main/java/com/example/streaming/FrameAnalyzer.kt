package com.example.streaming

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs

/**
 * Downscales CameraX frames for fast Gemini uploads and detects scene changes
 * so identical static frames are skipped to save latency and API quota.
 */
object FrameAnalyzer {
    private const val SAMPLE_W = 32
    private const val SAMPLE_H = 18
    private const val MAX_EDGE_PX = 1024

    private var lastSignature: IntArray? = null

    fun downscaleForGemini(source: Bitmap): Bitmap {
        val maxDim = maxOf(source.width, source.height)
        if (maxDim <= MAX_EDGE_PX) return source
        val ratio = MAX_EDGE_PX.toFloat() / maxDim.toFloat()
        val width = (source.width * ratio).toInt().coerceAtLeast(1)
        val height = (source.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }

    /**
     * Returns perceptual luminance difference percentage (0..100) vs the last analyzed frame.
     */
    fun computeSceneChangePercent(bitmap: Bitmap, commitAsReference: Boolean = false): Float {
        val thumb = Bitmap.createScaledBitmap(bitmap, SAMPLE_W, SAMPLE_H, false)
        val current = IntArray(SAMPLE_W * SAMPLE_H)
        var idx = 0
        for (y in 0 until SAMPLE_H) {
            for (x in 0 until SAMPLE_W) {
                val pixel = thumb.getPixel(x, y)
                val lum = (Color.red(pixel) * 299 + Color.green(pixel) * 587 + Color.blue(pixel) * 114) / 1000
                current[idx++] = lum
            }
        }
        if (thumb !== bitmap) {
            thumb.recycle()
        }

        val prev = lastSignature
        if (prev == null || prev.size != current.size) {
            if (commitAsReference) lastSignature = current
            return 100f
        }

        var diffSum = 0L
        for (i in current.indices) {
            diffSum += abs(current[i] - prev[i])
        }
        val pct = (diffSum.toFloat() / (current.size * 255f)) * 100f
        if (commitAsReference) lastSignature = current
        return pct
    }

    fun reset() {
        lastSignature = null
    }
}
