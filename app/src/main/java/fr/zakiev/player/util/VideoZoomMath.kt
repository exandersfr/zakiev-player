package fr.zakiev.player.util

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure zoom and scaling calculations for Zakiev Player's video surface:
 * - Automatic 4-edge fill (proportional center-crop with zero distortion)
 * - Continuous manual pinch zoom (100%..400%) for both OpenGL ES2 and direct SurfaceView vouts
 */
object VideoZoomMath {
    const val MIN_MANUAL_ZOOM: Float = 1.0f
    const val MAX_MANUAL_ZOOM: Float = 4.0f
    const val SNAP_TO_FIT_THRESHOLD: Float = 1.03f
    const val AUTO_FILL_HAPTIC_TOLERANCE: Float = 0.025f

    fun clampManualZoom(zoom: Float): Float {
        if (!zoom.isFinite()) return MIN_MANUAL_ZOOM
        return zoom.coerceIn(MIN_MANUAL_ZOOM, MAX_MANUAL_ZOOM)
    }

    /**
     * Snaps a released manual zoom very close to 1.0x cleanly back to 1.0x (Adapter / Fit).
     */
    fun snapManualZoomOnEnd(zoom: Float): Float {
        val clamped = clampManualZoom(zoom)
        return if (clamped < SNAP_TO_FIT_THRESHOLD) MIN_MANUAL_ZOOM else clamped
    }

    fun isNearAutoFillZoom(zoom: Float, autoFillZoom: Float): Boolean {
        if (!zoom.isFinite() || !autoFillZoom.isFinite()) return false
        if (autoFillZoom <= 1.05f) return false
        return abs(zoom - autoFillZoom) <= AUTO_FILL_HAPTIC_TOLERANCE
    }

    /**
     * Computes effective display dimensions taking 90°/270° rotation and pixel aspect ratio (SAR) into account.
     */
    fun computeDisplayDimensions(
        rawWidth: Int,
        rawHeight: Int,
        sarNum: Int,
        sarDen: Int,
        isRotated90Or270: Boolean,
    ): Pair<Int, Int>? {
        if (rawWidth <= 0 || rawHeight <= 0) return null
        // Apply SAR to the original horizontal axis BEFORE applying 90°/270° rotation, bounded to avoid Long->Int overflow
        val sarAdjustedRawW = if (sarNum > 0 && sarDen > 0 && sarNum != sarDen) {
            ((rawWidth.toLong() * sarNum.toLong()) / sarDen.toLong()).coerceIn(1L, 32_768L).toInt()
        } else {
            rawWidth
        }
        val safeRawH = rawHeight.coerceAtMost(32_768)
        return if (isRotated90Or270) {
            safeRawH to sarAdjustedRawW
        } else {
            sarAdjustedRawW to safeRawH
        }
    }

    /**
     * Computes LibVLC's `MediaPlayer.setScale(float)` value corresponding to [manualZoomFactor]
     * relative to Fit (`1.0f` = full image inside container, `autoFillZoom` = fills all 4 edges).
     */
    fun computeVlcScaleForManualZoom(
        surfaceWidth: Int,
        surfaceHeight: Int,
        videoDisplayWidth: Int,
        videoDisplayHeight: Int,
        manualZoomFactor: Float,
    ): Float? {
        if (surfaceWidth <= 0 || surfaceHeight <= 0 || videoDisplayWidth <= 0 || videoDisplayHeight <= 0) {
            return null
        }
        val zoom = clampManualZoom(manualZoomFactor)
        val fitScale = min(
            surfaceWidth.toFloat() / videoDisplayWidth.toFloat(),
            surfaceHeight.toFloat() / videoDisplayHeight.toFloat(),
        )
        if (!fitScale.isFinite() || fitScale <= 0f) return null
        return fitScale * zoom
    }

    /**
     * Computes the exact zoom factor (relative to Fit = 1.0f) that fills all 4 edges
     * (top, bottom, left, right) proportionally without distortion.
     */
    fun computeAutoFillZoomFactor(
        surfaceWidth: Int,
        surfaceHeight: Int,
        videoDisplayWidth: Int,
        videoDisplayHeight: Int,
    ): Float {
        if (surfaceWidth <= 0 || surfaceHeight <= 0 || videoDisplayWidth <= 0 || videoDisplayHeight <= 0) {
            return MIN_MANUAL_ZOOM
        }
        val scaleW = surfaceWidth.toFloat() / videoDisplayWidth.toFloat()
        val scaleH = surfaceHeight.toFloat() / videoDisplayHeight.toFloat()
        val fitScale = min(scaleW, scaleH)
        val fillScale = max(scaleW, scaleH)
        if (!fitScale.isFinite() || !fillScale.isFinite() || fitScale <= 0f) {
            return MIN_MANUAL_ZOOM
        }
        return (fillScale / fitScale).coerceIn(MIN_MANUAL_ZOOM, MAX_MANUAL_ZOOM)
    }

    /**
     * Computes centered SurfaceView layout dimensions (width, height) for direct-surface vout fallback
     * when applying [manualZoomFactor] over a Fit layout.
     */
    fun computeSurfaceSizeForManualZoom(
        surfaceWidth: Int,
        surfaceHeight: Int,
        videoDisplayWidth: Int,
        videoDisplayHeight: Int,
        manualZoomFactor: Float,
    ): Pair<Int, Int>? {
        if (surfaceWidth <= 0 || surfaceHeight <= 0 || videoDisplayWidth <= 0 || videoDisplayHeight <= 0) {
            return null
        }
        val zoom = clampManualZoom(manualZoomFactor).toDouble()
        val videoAr = videoDisplayWidth.toDouble() / videoDisplayHeight.toDouble()
        val screenAr = surfaceWidth.toDouble() / surfaceHeight.toDouble()
        val fitW: Double
        val fitH: Double
        if (screenAr < videoAr) {
            fitW = surfaceWidth.toDouble()
            fitH = surfaceWidth.toDouble() / videoAr
        } else {
            fitH = surfaceHeight.toDouble()
            fitW = surfaceHeight.toDouble() * videoAr
        }
        val targetW = (fitW * zoom).roundToInt().coerceAtLeast(1)
        val targetH = (fitH * zoom).roundToInt().coerceAtLeast(1)
        return targetW to targetH
    }
}
