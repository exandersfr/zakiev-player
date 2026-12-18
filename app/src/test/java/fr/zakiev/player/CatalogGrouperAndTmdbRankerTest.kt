package fr.zakiev.player

import fr.zakiev.player.data.TmdbCandidateRanker
import fr.zakiev.player.data.TmdbRankCandidate
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.model.RemoteMediaItem
import fr.zakiev.player.ui.library.CatalogGrouper
import fr.zakiev.player.ui.library.RemoteCatalogEntry
import fr.zakiev.player.util.MediaTitleParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogGrouperAndTmdbRankerTest {

    @Test
    fun tmdbRanker_picksDoctorWho2005Over1963And2023WhenNoYear() {
        val candidates = listOf(
            TmdbRankCandidate(
                id = 121,
                title = "Doctor Who",
                originalTitle = "Doctor Who",
                year = 1963,
                voteCount = 650,
                popularity = 120.0,
                hasPoster = true,
                hasOverview = true,
            ),
            TmdbRankCandidate(
                id = 57243,
                title = "Doctor Who",
                originalTitle = "Doctor Who",
                year = 2005,
                voteCount = 3150,
                popularity = 240.0,
                hasPoster = true,
                hasOverview = true,
            ),
            TmdbRankCandidate(
                id = 239770,
                title = "Doctor Who",
                originalTitle = "Doctor Who",
                year = 2023,
                voteCount = 420,
                popularity = 110.0,
                hasPoster = true,
                hasOverview = true,
            ),
        )

        val drWhoQuery = MediaTitleParser.parse("Dr Who S01E01.mkv")
        val ranked = TmdbCandidateRanker.rank(candidates, drWhoQuery)
        assertEquals(57243, ranked.first().first.id)

        val explicit1963 = MediaTitleParser.parse("Doctor Who (1963) S01E01.mkv")
        val rankedClassic = TmdbCandidateRanker.rank(candidates, explicit1963)
        assertEquals(121, rankedClassic.first().first.id)
    }

    @Test
    fun parser_recoversNestedSeasonAndGrandparentShowWithYear() {
        val parsed = MediaTitleParser.parse(
            fileNameOrTitle = "01 - Rose.mkv",
            folderName = "S1",
            parentFolderName = "Doctor Who (2005)",
        )
        assertTrue(parsed.isEpisode)
        assertEquals("Doctor Who", parsed.cleanTitle)
        assertEquals(2005, parsed.year)
        assertEquals(1, parsed.season)
        assertEquals(1, parsed.episode)
    }

    @Test
    fun catalogGrouper_groupsSeriesIntoSeasonsAndKeepsMoviesSeparate() {
        val drWhoMeta1 = MediaMetadata(
            mediaKey = "remote:ep1",
            tmdbId = 57243,
            isEpisode = true,
            title = "Doctor Who",
            episodeTitle = "Rose",
            seasonNumber = 1,
            episodeNumber = 1,
            year = "2005",
            rating = 7.6,
        )
        val drWhoMeta2 = drWhoMeta1.copy(
            mediaKey = "remote:ep2",
            episodeTitle = "New Earth",
            seasonNumber = 2,
            episodeNumber = 1,
        )
        val movieMeta = MediaMetadata(
            mediaKey = "remote:mov1",
            tmdbId = 157336,
            isEpisode = false,
            title = "Interstellar",
            year = "2014",
            rating = 8.4,
        )

        val items = listOf(
            RemoteMediaItem(
                id = "ep2",
                fileName = "Doctor.Who.S02E01.mkv",
                title = "Doctor Who S02E01",
                folderName = "Doctor Who • Saison 2",
                folderId = "f2",
                sizeBytes = 1000L,
                extension = "MKV",
                isAvailable = true,
                driveLabel = null,
                subtitles = emptyList(),
                tmdb = drWhoMeta2,
            ),
            RemoteMediaItem(
                id = "ep1",
                fileName = "Doctor.Who.S01E01.mkv",
                title = "Doctor Who S01E01",
                folderName = "Doctor Who • Saison 1",
                folderId = "f1",
                sizeBytes = 1000L,
                extension = "MKV",
                isAvailable = true,
                driveLabel = null,
                subtitles = emptyList(),
                tmdb = drWhoMeta1,
            ),
            // Episode without TMDB yet should still merge into Doctor Who under S3!
            RemoteMediaItem(
                id = "ep3",
                fileName = "Dr Who S03E01.mkv",
                title = "Dr Who S03E01",
                folderName = "S3",
                folderId = "f3",
                sizeBytes = 1000L,
                extension = "MKV",
                isAvailable = true,
                driveLabel = null,
                subtitles = emptyList(),
                tmdb = null,
            ),
            RemoteMediaItem(
                id = "mov1",
                fileName = "Interstellar (2014).mkv",
                title = "Interstellar",
                folderName = "Films",
                folderId = "fmov",
                sizeBytes = 5000L,
                extension = "MKV",
                isAvailable = true,
                driveLabel = null,
                subtitles = emptyList(),
                tmdb = movieMeta,
            ),
        )

        val grouped = CatalogGrouper.groupRemote(items)
        assertEquals(2, grouped.size)

        val series = grouped.filterIsInstance<RemoteCatalogEntry.Series>().single()
        assertEquals("Doctor Who", series.title)
        assertEquals(listOf(1, 2, 3), series.seasons.map { it.seasonNumber })
        assertEquals(3, series.episodeCount)

        val movie = grouped.filterIsInstance<RemoteCatalogEntry.Movie>().single()
        assertEquals("Interstellar", movie.sortTitle)
    }
}
