package fr.zakiev.player

import fr.zakiev.player.util.MediaTitleParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTitleParserTest {

    @Test
    fun parse_extractsMovieTitleAndYearFromSceneFilename() {
        val parsed = MediaTitleParser.parse(
            "Harry Potter and the Half-Blood Prince (2009) MULTi VF2 2160p 10bit HDR x265.mkv"
        )
        assertFalse(parsed.isEpisode)
        assertEquals("Harry Potter and the Half-Blood Prince", parsed.cleanTitle)
        assertEquals(2009, parsed.year)
    }

    @Test
    fun parse_extractsSeriesSeasonAndEpisode() {
        val parsed = MediaTitleParser.parse("Breaking.Bad.S02E05.1080p.BluRay.x264.mkv")
        assertTrue(parsed.isEpisode)
        assertEquals("Breaking Bad", parsed.cleanTitle)
        assertEquals(2, parsed.season)
        assertEquals(5, parsed.episode)
        assertEquals("S02E05", parsed.episodeCode)
    }

    @Test
    fun parse_handlesAlternateXFormat() {
        val parsed = MediaTitleParser.parse("Game of Thrones 1x09 Baelor.mkv")
        assertTrue(parsed.isEpisode)
        assertEquals("Game of Thrones", parsed.cleanTitle)
        assertEquals(1, parsed.season)
        assertEquals(9, parsed.episode)
    }

    @Test
    fun parse_fallsBackToFolderNameForBareEpisodeFiles() {
        val parsed = MediaTitleParser.parse(
            fileNameOrTitle = "Episode 03.mkv",
            folderName = "Arcane Saison 2",
        )
        assertTrue(parsed.isEpisode)
        assertEquals("Arcane", parsed.cleanTitle)
        assertEquals(2, parsed.season)
        assertEquals(3, parsed.episode)
    }

    @Test
    fun parse_stripsBracketedAndBracedTagsSafely() {
        val parsed = MediaTitleParser.parse(
            "[Fansub] Dune Part Two (2024) {edition-IMAX} [2160p HDR].mkv"
        )
        assertFalse(parsed.isEpisode)
        assertEquals("Dune Part Two", parsed.cleanTitle)
        assertEquals(2024, parsed.year)
    }
}
