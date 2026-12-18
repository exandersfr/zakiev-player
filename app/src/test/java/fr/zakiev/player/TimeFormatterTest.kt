package fr.zakiev.player

import fr.zakiev.player.util.TimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeFormatterTest {

    @Test
    fun formatDuration_formatsMinutesAndHours() {
        assertEquals("00:00", TimeFormatter.formatDuration(0L))
        assertEquals("00:00", TimeFormatter.formatDuration(-5000L))
        assertEquals("00:45", TimeFormatter.formatDuration(45_000L))
        assertEquals("12:05", TimeFormatter.formatDuration(725_000L))
        assertEquals("1:02:03", TimeFormatter.formatDuration(3_723_000L))
    }

    @Test
    fun formatDelta_addsExplicitSign() {
        assertEquals("+00:10", TimeFormatter.formatDelta(10_000L))
        assertEquals("-00:10", TimeFormatter.formatDelta(-10_000L))
        assertEquals("+01:30", TimeFormatter.formatDelta(90_000L))
    }

    @Test
    fun clampPipAspectRatio_keepsAndroidValidRange() {
        // Ultra-wide 21:9 cinema (2.55:1) must clamp <= 2.38
        val (wideW, wideH) = TimeFormatter.clampPipAspectRatio(3840, 1500)
        val wideRatio = wideW.toDouble() / wideH.toDouble()
        assertTrue("Expected <= 2.39, got $wideRatio", wideRatio in 0.42..2.39)

        // Very tall portrait (0.25:1) must clamp >= 0.42
        val (tallW, tallH) = TimeFormatter.clampPipAspectRatio(300, 1200)
        val tallRatio = tallW.toDouble() / tallH.toDouble()
        assertTrue("Expected >= 0.42, got $tallRatio", tallRatio in 0.42..2.39)

        // Zero / invalid fallback -> 16:9
        assertEquals(16 to 9, TimeFormatter.clampPipAspectRatio(0, 0))
    }
}
