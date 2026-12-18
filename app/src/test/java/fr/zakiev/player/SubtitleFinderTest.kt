package fr.zakiev.player

import fr.zakiev.player.data.SubtitleFinder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleFinderTest {

    @Test
    fun matchCandidateNames_ranksExactAndFrenchSubtitlesHighest() {
        val candidates = listOf(
            "Dune.2021.1080p.en.srt",
            "Dune.2021.1080p.fr.srt",
            "Dune.2021.1080p.ass",
            "OtherMovie.fr.srt",
            "Dune.2021.1080p.nfo",
        )
        val ranked = SubtitleFinder.matchCandidateNames("Dune.2021.1080p.mkv", candidates)
        assertEquals(3, ranked.size)
        assertEquals("Dune.2021.1080p.ass", ranked[0].first)
        assertEquals("Dune.2021.1080p.fr.srt", ranked[1].first)
        assertEquals("Dune.2021.1080p.en.srt", ranked[2].first)
    }

    @Test
    fun matchCandidateNames_ignoresUnrelatedFiles() {
        val ranked = SubtitleFinder.matchCandidateNames(
            "Inception.mp4",
            listOf("Inception2.srt", "notes.txt", "poster.jpg"),
        )
        assertTrue(ranked.isEmpty())
    }
}
