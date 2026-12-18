package fr.zakiev.player

import fr.zakiev.player.data.DurationFilterConfig
import fr.zakiev.player.data.DurationFilterSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DurationFilterTest {

    @Test
    fun defaultConfig_excludesShortClipsAndKeepsMoviesAndUnknownDuration() {
        val cfg = DurationFilterConfig()
        assertTrue(cfg.enabled)
        assertEquals("5 min", cfg.minLabel)
        assertEquals("Illimité", cfg.maxLabel)

        // 14s TikTok & 2 min clip -> excluded
        assertFalse(cfg.matches(14_000L))
        assertFalse(cfg.matches(2 * 60_000L))
        // 5 min exact & 45 min episode & 3h movie -> kept
        assertTrue(cfg.matches(5 * 60_000L))
        assertTrue(cfg.matches(45 * 60_000L))
        assertTrue(cfg.matches(180 * 60_000L))
        // Unknown duration (0L from MediaStore for MKVs) -> ALWAYS kept
        assertTrue(cfg.matches(0L))
    }

    @Test
    fun enforcesBothMinAndMaxDurationWhenConfigured() {
        // min = 10 min (index 5), max = 2 h (index 12)
        val cfg = DurationFilterConfig(enabled = true, minStepIndex = 5, maxStepIndex = 12)
        assertEquals("10 min", cfg.minLabel)
        assertEquals("2 h", cfg.maxLabel)

        assertFalse(cfg.matches(5 * 60_000L))
        assertTrue(cfg.matches(45 * 60_000L))
        assertTrue(cfg.matches(120 * 60_000L))
        assertFalse(cfg.matches(150 * 60_000L))
    }

    @Test
    fun disabledFilter_acceptsAllDurations() {
        val cfg = DurationFilterConfig(enabled = false, minStepIndex = 6, maxStepIndex = 10)
        assertTrue(cfg.matches(5_000L))
        assertTrue(cfg.matches(400 * 60_000L))
    }

    @Test
    fun clampRange_keepsMinStrictlyBelowMax() {
        val (minI, maxI) = DurationFilterSteps.clampRange(10, 10)
        assertTrue(minI < maxI)
        val (min2, max2) = DurationFilterSteps.clampRange(-5, 999)
        assertEquals(0, min2)
        assertEquals(DurationFilterSteps.lastIndex, max2)
    }
}
