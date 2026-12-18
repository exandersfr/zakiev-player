package fr.zakiev.player

import fr.zakiev.player.model.VideoScaleMode
import fr.zakiev.player.util.VideoZoomMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.videolan.libvlc.MediaPlayer

class VideoZoomMathTest {

    @Test
    fun scaleModeMapsFillToCenterCropAndStretchToAnamorphicFill() {
        // LibVLC's SURFACE_FIT_SCREEN zooms proportionally to fill all 4 edges (top/bottom/left/right) without distortion.
        // LibVLC's SURFACE_FILL stretches width & height independently to screen bounds.
        assertEquals(MediaPlayer.ScaleType.SURFACE_BEST_FIT, VideoScaleMode.FIT.toVlcScaleType())
        assertEquals(MediaPlayer.ScaleType.SURFACE_FIT_SCREEN, VideoScaleMode.FILL.toVlcScaleType())
        assertEquals(MediaPlayer.ScaleType.SURFACE_FILL, VideoScaleMode.STRETCH.toVlcScaleType())
        assertEquals(MediaPlayer.ScaleType.SURFACE_16_9, VideoScaleMode.RATIO_16_9.toVlcScaleType())
        assertEquals(MediaPlayer.ScaleType.SURFACE_4_3, VideoScaleMode.RATIO_4_3.toVlcScaleType())
        assertEquals(MediaPlayer.ScaleType.SURFACE_ORIGINAL, VideoScaleMode.ORIGINAL.toVlcScaleType())
    }

    @Test
    fun autoFillZoomFillsAllFourEdgesForWiderAndNarrowerAspectRatios() {
        // 16:9 video (1920x1080) on 20:9 landscape phone (2400x1080) -> 1.25x zoom (2400x1350)
        val zoom16x9On20x9 = VideoZoomMath.computeAutoFillZoomFactor(2400, 1080, 1920, 1080)
        assertEquals(1.25f, zoom16x9On20x9, 0.001f)

        // 2.40:1 ultrawide movie (1920x800) on 20:9 phone (2400x1080) -> 1.08x zoom (2592x1080, removes top/bottom bars)
        val zoomCinemaOn20x9 = VideoZoomMath.computeAutoFillZoomFactor(2400, 1080, 1920, 800)
        assertEquals(1.08f, zoomCinemaOn20x9, 0.001f)

        // 2.40:1 movie (1920x800) on 16:9 screen (1920x1080) -> 1.35x zoom (2592x1080)
        val zoomCinemaOn16x9 = VideoZoomMath.computeAutoFillZoomFactor(1920, 1080, 1920, 800)
        assertEquals(1.35f, zoomCinemaOn16x9, 0.001f)

        // 4:3 video (1440x1080) on 20:9 phone (2400x1080) -> 1.6667x zoom
        val zoom4x3On20x9 = VideoZoomMath.computeAutoFillZoomFactor(2400, 1080, 1440, 1080)
        assertEquals(1.6667f, zoom4x3On20x9, 0.001f)
    }

    @Test
    fun vlcScaleMatchesNativeFitAndFillAcrossResolutions() {
        // 720p on 2400x1080: fit = 1.5x, fill (1.25x manual) = 1.875x, 2x manual = 3.0x
        assertEquals(1.5f, VideoZoomMath.computeVlcScaleForManualZoom(2400, 1080, 1280, 720, 1.0f)!!, 0.001f)
        assertEquals(1.875f, VideoZoomMath.computeVlcScaleForManualZoom(2400, 1080, 1280, 720, 1.25f)!!, 0.001f)
        assertEquals(3.0f, VideoZoomMath.computeVlcScaleForManualZoom(2400, 1080, 1280, 720, 2.0f)!!, 0.001f)

        // 4K (3840x2160) on 2400x1080: fit = 0.5x, fill (1.25x manual) = 0.625x
        assertEquals(0.5f, VideoZoomMath.computeVlcScaleForManualZoom(2400, 1080, 3840, 2160, 1.0f)!!, 0.001f)
        assertEquals(0.625f, VideoZoomMath.computeVlcScaleForManualZoom(2400, 1080, 3840, 2160, 1.25f)!!, 0.001f)

        // Invalid dims return null safely
        assertNull(VideoZoomMath.computeVlcScaleForManualZoom(0, 1080, 1920, 1080, 1.5f))
        assertNull(VideoZoomMath.computeVlcScaleForManualZoom(2400, 1080, 0, 1080, 1.5f))
    }

    @Test
    fun directSurfaceSizeCoversAllFourEdgesProportionally() {
        // 16:9 on 2400x1080 at 1.25x -> 2400x1350 (>= 2400 and >= 1080)
        val size1 = VideoZoomMath.computeSurfaceSizeForManualZoom(2400, 1080, 1920, 1080, 1.25f)
        assertNotNull(size1)
        assertEquals(2400, size1!!.first)
        assertEquals(1350, size1.second)

        // 2.40:1 on 2400x1080 at 1.08x -> 2592x1080 (>= 2400 and >= 1080)
        val size2 = VideoZoomMath.computeSurfaceSizeForManualZoom(2400, 1080, 1920, 800, 1.08f)
        assertNotNull(size2)
        assertEquals(2592, size2!!.first)
        assertEquals(1080, size2.second)
    }

    @Test
    fun displayDimensionsHandleRotationAndSarSafely() {
        assertEquals(1080 to 1920, VideoZoomMath.computeDisplayDimensions(1920, 1080, 1, 1, isRotated90Or270 = true))
        assertEquals(1920 to 1080, VideoZoomMath.computeDisplayDimensions(1440, 1080, 4, 3, isRotated90Or270 = false))
        // Guard against zero SAR denominator
        assertEquals(1920 to 1080, VideoZoomMath.computeDisplayDimensions(1920, 1080, 1, 0, isRotated90Or270 = false))
        assertNull(VideoZoomMath.computeDisplayDimensions(0, 1080, 1, 1, isRotated90Or270 = false))
    }

    @Test
    fun clampSnapAndAutoFillThresholdWorkCleanly() {
        assertEquals(1.0f, VideoZoomMath.clampManualZoom(Float.NaN), 0.0001f)
        assertEquals(1.0f, VideoZoomMath.clampManualZoom(0.4f), 0.0001f)
        assertEquals(4.0f, VideoZoomMath.clampManualZoom(9.5f), 0.0001f)

        assertEquals(1.0f, VideoZoomMath.snapManualZoomOnEnd(1.02f), 0.0001f)
        assertEquals(1.05f, VideoZoomMath.snapManualZoomOnEnd(1.05f), 0.0001f)

        assertTrue(VideoZoomMath.isNearAutoFillZoom(1.24f, 1.25f))
        assertFalse(VideoZoomMath.isNearAutoFillZoom(1.40f, 1.25f))
        assertFalse(VideoZoomMath.isNearAutoFillZoom(1.00f, 1.00f))
    }
}
