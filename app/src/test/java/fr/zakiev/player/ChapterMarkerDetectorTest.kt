package fr.zakiev.player

import fr.zakiev.player.util.ChapterMarkerDetector
import fr.zakiev.player.util.DetectedPlaybackMarkers
import fr.zakiev.player.util.MediaChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterMarkerDetectorTest {

    @Test
    fun detectsAnimeOpeningAndEndingChaptersExactly() {
        val duration = 24 * 60_000L // 24 min
        val chapters = listOf(
            MediaChapter(0, "Prologue", 0L, 90_000L),
            MediaChapter(1, "OP", 90_000L, 180_000L),
            MediaChapter(2, "Part A", 180_000L, 700_000L),
            MediaChapter(3, "Part B", 700_000L, 1_320_000L),
            MediaChapter(4, "ED", 1_320_000L, 1_410_000L),
            MediaChapter(5, "Preview", 1_410_000L, duration),
        )
        val markers = ChapterMarkerDetector.detect(chapters, duration)
        assertNotNull(markers.introWindow)
        assertEquals(90_000L, markers.introWindow!!.startMs)
        assertEquals(180_000L, markers.introWindow!!.endMs)
        assertTrue(markers.hasExactOutroChapter)
        assertEquals(1_320_000L, markers.outroStartMs)
        assertEquals(1_320_000L, ChapterMarkerDetector.nextEpisodePromptStartMs(duration, markers))
    }

    @Test
    fun frenchGeneriqueDeFinIsOutroNotIntro() {
        val duration = 45 * 60_000L
        val chapters = listOf(
            MediaChapter(0, "Générique de début", 40_000L, 120_000L),
            MediaChapter(1, "Acte 1", 120_000L, 2_580_000L),
            MediaChapter(2, "Générique de fin", 2_580_000L, duration),
        )
        val markers = ChapterMarkerDetector.detect(chapters, duration)
        assertEquals(40_000L, markers.introWindow?.startMs)
        assertEquals(120_000L, markers.introWindow?.endMs)
        assertEquals(2_580_000L, markers.outroStartMs)
        assertTrue(markers.hasExactOutroChapter)
    }

    @Test
    fun fallbackPromptUses30SecondsWhenNoChaptersExist() {
        val duration = 42 * 60_000L
        val markers = ChapterMarkerDetector.detect(emptyList(), duration)
        assertNull(markers.introWindow)
        assertNull(markers.outroStartMs)
        assertFalse(markers.hasExactOutroChapter)
        assertEquals(duration - 30_000L, ChapterMarkerDetector.nextEpisodePromptStartMs(duration, markers))
    }

    @Test
    fun veryShortClipReturnsNullFallbackPrompt() {
        assertNull(ChapterMarkerDetector.nextEpisodePromptStartMs(45_000L, DetectedPlaybackMarkers()))
    }
}
