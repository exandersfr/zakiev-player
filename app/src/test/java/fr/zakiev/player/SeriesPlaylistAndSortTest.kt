package fr.zakiev.player

import fr.zakiev.player.data.LibrarySortOrder
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.model.RemoteMediaItem
import fr.zakiev.player.model.SleepTimerOption
import fr.zakiev.player.ui.library.CatalogGrouper
import fr.zakiev.player.ui.library.RemoteCatalogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesPlaylistAndSortTest {

    private fun remoteItem(
        id: String,
        fileName: String,
        folderName: String = "Videos",
        addedAtSec: Long = 0L,
        tmdb: MediaMetadata? = null,
    ): RemoteMediaItem = RemoteMediaItem(
        id = id,
        fileName = fileName,
        title = fileName.substringBeforeLast('.'),
        folderName = folderName,
        folderId = folderName,
        sizeBytes = 1_000_000L,
        extension = "mkv",
        isAvailable = true,
        driveLabel = "Drive D:",
        subtitles = emptyList(),
        tmdb = tmdb,
        addedAtSec = addedAtSec,
    )

    @Test
    fun remoteSeriesSpansMultipleSeasonsAndMoviesStayIsolated() {
        val s1e1 = remoteItem("1", "Breaking.Bad.S01E01.mkv", "Breaking Bad • Saison 1", 100)
        val s1e2 = remoteItem("2", "Breaking.Bad.S01E02.mkv", "Breaking Bad • Saison 1", 200)
        val s2e1 = remoteItem("3", "Breaking.Bad.S02E01.mkv", "Breaking Bad • Saison 2", 300)
        val mov1 = remoteItem("4", "Inception.2010.mkv", "Movies", 400)
        val mov2 = remoteItem("5", "Interstellar.2014.mkv", "Movies", 500)

        val grouped = CatalogGrouper.groupRemote(listOf(s2e1, s1e2, mov1, s1e1, mov2))
        val series = grouped.filterIsInstance<RemoteCatalogEntry.Series>().single()
        val allEpisodes = series.seasons.flatMap { s -> s.episodes.map { it.item } }

        assertEquals(listOf("1", "2", "3"), allEpisodes.map { it.id })
        assertEquals(2, grouped.filterIsInstance<RemoteCatalogEntry.Movie>().size)
    }

    @Test
    fun sleepTimerOptionActiveStateIsDeterministic() {
        assertFalse(SleepTimerOption.OFF.isActive)
        assertTrue(SleepTimerOption.MIN_15.isActive)
        assertTrue(SleepTimerOption.MIN_30.isActive)
        assertTrue(SleepTimerOption.MIN_45.isActive)
        assertTrue(SleepTimerOption.MIN_60.isActive)
        assertTrue(SleepTimerOption.END_OF_VIDEO.isActive)
        assertEquals(30, SleepTimerOption.MIN_30.minutes)
    }

    @Test
    fun catalogSortOrdersRemoteByRecentRatingYearAndTitle() {
        val m1 = remoteItem(
            id = "1",
            fileName = "Alpha.mkv",
            addedAtSec = 100,
            tmdb = MediaMetadata("remote:1", tmdbId = 1, isEpisode = false, title = "Alpha", year = "2024", rating = 6.5),
        )
        val m2 = remoteItem(
            id = "2",
            fileName = "Beta.mkv",
            addedAtSec = 500,
            tmdb = MediaMetadata("remote:2", tmdbId = 2, isEpisode = false, title = "Beta", year = "2010", rating = 9.1),
        )
        val m3 = remoteItem(
            id = "3",
            fileName = "Gamma.mkv",
            addedAtSec = 300,
            tmdb = MediaMetadata("remote:3", tmdbId = 3, isEpisode = false, title = "Gamma", year = "2020", rating = 7.8),
        )
        val grouped = CatalogGrouper.groupRemote(listOf(m1, m2, m3))

        assertEquals(listOf("Alpha", "Beta", "Gamma"), CatalogGrouper.sortRemote(grouped, LibrarySortOrder.TITLE).map { it.sortTitle })
        assertEquals(listOf("Beta", "Gamma", "Alpha"), CatalogGrouper.sortRemote(grouped, LibrarySortOrder.RECENT).map { it.sortTitle })
        assertEquals(listOf("Beta", "Gamma", "Alpha"), CatalogGrouper.sortRemote(grouped, LibrarySortOrder.RATING).map { it.sortTitle })
        assertEquals(listOf("Alpha", "Gamma", "Beta"), CatalogGrouper.sortRemote(grouped, LibrarySortOrder.YEAR).map { it.sortTitle })
    }
}
