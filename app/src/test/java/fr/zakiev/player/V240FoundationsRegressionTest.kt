package fr.zakiev.player

import fr.zakiev.player.data.MetadataCacheCodec
import fr.zakiev.player.data.SubtitleFinder
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.util.AudioLanguagePreference
import fr.zakiev.player.util.AudioTrackCandidate
import fr.zakiev.player.util.AudioTrackSelector
import fr.zakiev.player.util.ChapterMarkerDetector
import fr.zakiev.player.util.MediaChapter
import fr.zakiev.player.util.MediaTitleParser
import fr.zakiev.player.util.NaturalOrderComparator
import fr.zakiev.player.util.NetBounds
import fr.zakiev.player.util.TimeFormatter
import fr.zakiev.player.util.VideoZoomMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V240FoundationsRegressionTest {

    @Test
    fun chapterDetector_detectsOpeningCreditsAndRejectsNarrativeFalsePositives() {
        val chapters = listOf(
            MediaChapter(0, "Opening Credits", 60_000L, 150_000L),
            MediaChapter(1, "Defending the Wall", 1_900_000L, 2_200_000L),
            MediaChapter(2, "End Credits", 2_300_000L, 2_520_000L),
            MediaChapter(3, "Post-Credits Scene", 2_450_000L, 2_520_000L),
        )
        val markers = ChapterMarkerDetector.detect(chapters, 2_520_000L)
        assertNotNull("Opening Credits must be detected as intro", markers.introWindow)
        assertEquals(60_000L, markers.introWindow!!.startMs)
        assertEquals(150_000L, markers.introWindow!!.endMs)
        assertEquals(2_300_000L, markers.outroStartMs)

        // Long movie must NOT trigger Skip Intro at 45 min
        val movieChapters = listOf(
            MediaChapter(0, "Opening the Vault", 2_700_000L, 2_820_000L),
            MediaChapter(1, "O Outro Lado", 6_500_000L, 6_800_000L),
        )
        val movieMarkers = ChapterMarkerDetector.detect(movieChapters, 7_200_000L)
        assertNull(movieMarkers.introWindow)
        assertNull(movieMarkers.outroStartMs)
    }

    @Test
    fun audioSelector_handlesSubfrenchGeoTokensAndCommentaryPenalties() {
        val tracksGeo = listOf(
            AudioTrackCandidate(1, "English (Canada) 5.1", "eng"),
            AudioTrackCandidate(2, "Français 5.1", "fre"),
        )
        assertEquals(2, AudioTrackSelector.selectPreferredTrackId(tracksGeo, AudioLanguagePreference.FRENCH_VFQ))
        assertEquals(1, AudioTrackSelector.selectPreferredTrackId(tracksGeo, AudioLanguagePreference.ENGLISH))

        val tracksSubFrench = listOf(
            AudioTrackCandidate(1, "Japanese SubFrench", "jpn"),
            AudioTrackCandidate(2, "Français VFF", "fre"),
        )
        assertEquals(1, AudioTrackSelector.selectPreferredTrackId(tracksSubFrench, AudioLanguagePreference.JAPANESE))
        assertEquals(2, AudioTrackSelector.selectPreferredTrackId(tracksSubFrench, AudioLanguagePreference.FRENCH_VFF))

        val tracksCommentary = listOf(
            AudioTrackCandidate(1, "VFF Commentaire réalisateur", "fre"),
            AudioTrackCandidate(2, "VFQ 5.1", "fre"),
        )
        assertEquals(2, AudioTrackSelector.selectPreferredTrackId(tracksCommentary, AudioLanguagePreference.FRENCH_VFF))
    }

    @Test
    fun videoZoomMath_appliesSarBeforeRotationAndGuardsOverflow() {
        val rotated = VideoZoomMath.computeDisplayDimensions(
            rawWidth = 720,
            rawHeight = 576,
            sarNum = 16,
            sarDen = 11,
            isRotated90Or270 = true,
        )
        assertNotNull(rotated)
        assertEquals(576, rotated!!.first)
        assertEquals(1047, rotated.second)

        val huge = VideoZoomMath.computeDisplayDimensions(1920, 1080, 2_000_000, 1, false)
        assertNotNull(huge)
        assertEquals(32_768, huge!!.first)
    }

    @Test
    fun mediaTitleParser_handlesTrickyTitlesMultiEpisodesAnimeAndAspectRatios() {
        val frenchDispatch = MediaTitleParser.parse("The.French.Dispatch.2021.1080p.BluRay.mkv")
        assertEquals("The French Dispatch", frenchDispatch.cleanTitle)
        assertEquals(2021, frenchDispatch.year)
        assertFalse(frenchDispatch.isEpisode)

        val madameWeb = MediaTitleParser.parse("Madame.Web.2024.WEB-DL.mkv")
        assertEquals("Madame Web", madameWeb.cleanTitle)
        assertEquals(2024, madameWeb.year)

        val aspect = MediaTitleParser.parse("Zack.Snyders.Justice.League.4x3.2021.mkv")
        assertFalse(aspect.isEpisode)

        val multiEp = MediaTitleParser.parse("Breaking.Bad.S01E01E02.1080p.mkv")
        assertTrue(multiEp.isEpisode)
        assertEquals(1, multiEp.season)
        assertEquals(1, multiEp.episode)

        val ep1089 = MediaTitleParser.parse("One.Piece.S01E1089.1080p.mkv")
        assertTrue(ep1089.isEpisode)
        assertEquals(1089, ep1089.episode)

        val anime = MediaTitleParser.parse("[SubsPlease] Sousou no Frieren - 01 (1080p) [ABCD1234].mkv")
        assertTrue(anime.isEpisode)
        assertEquals("Sousou no Frieren", anime.cleanTitle)
        assertEquals(1, anime.episode)

        val special = MediaTitleParser.parse("01 - The Christmas Invasion.mkv", "Specials", "Doctor Who (2005)")
        assertTrue(special.isEpisode)
        assertEquals(0, special.season)
        assertEquals("Doctor Who", special.cleanTitle)
    }

    @Test
    fun subtitleFinder_excludesLongerSiblingVideoSubtitles() {
        val matches = SubtitleFinder.matchCandidateNames(
            videoFileName = "Matrix.mkv",
            candidateFileNames = listOf(
                "Matrix.fr.srt",
                "Matrix - Reloaded.fr.srt",
                "Matrix - Reloaded.en.srt",
            ),
            siblingVideoStems = setOf("matrix", "matrix - reloaded"),
        )
        assertEquals(listOf("Matrix.fr.srt"), matches.map { it.first })
    }

    @Test
    fun netBounds_validatesIpv6UlaStrictlyAndPreservesContentUriQuery() {
        assertTrue(NetBounds.isPrivateLanOrLocalHost("fd7a:115c:a1e0::1"))
        assertTrue(NetBounds.isPrivateLanOrLocalHost("fe80::1"))
        assertFalse(NetBounds.isPrivateLanOrLocalHost("fc::1"))
        assertEquals(
            "content://com.provider/open?id=42",
            NetBounds.stripQueryAndFragmentIfHttp("content://com.provider/open?id=42"),
        )
        assertEquals(
            "http://192.168.1.42:8765/api/stream/abc",
            NetBounds.stripQueryAndFragmentIfHttp("http://192.168.1.42:8765/api/stream/abc?token=secret"),
        )
    }

    @Test
    fun naturalComparatorTimeFormatterAndMetadataCodecEdgeCases() {
        assertTrue(NaturalOrderComparator.compare("Été 85", "Zorro") < 0)
        assertEquals("-2562047788015:12:55", TimeFormatter.formatDelta(Long.MIN_VALUE))

        val meta = MediaMetadata(
            mediaKey = "k1",
            tmdbId = 1,
            isEpisode = false,
            title = "Test",
            genres = listOf("Sci|Fi", "Drama"),
            cast = listOf("Actor | One", "Actor Two"),
        )
        val decoded = MetadataCacheCodec.decode(MetadataCacheCodec.encode(listOf(meta)))
        assertEquals(listOf("Sci|Fi", "Drama"), decoded["k1"]?.genres)
        assertEquals(listOf("Actor | One", "Actor Two"), decoded["k1"]?.cast)
    }
}
