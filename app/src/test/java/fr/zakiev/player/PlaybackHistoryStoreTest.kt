package fr.zakiev.player

import fr.zakiev.player.data.HistoryCodec
import fr.zakiev.player.data.PlaybackHistoryStore
import fr.zakiev.player.data.ResumePolicy
import fr.zakiev.player.data.WatchStatus
import fr.zakiev.player.model.PlaybackRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlaybackHistoryStoreTest {

    @Test
    fun resumePolicy_respectsMinOf5PercentOr3MinutesAnd95PercentCompleted() {
        // 40-min episode (2,400,000 ms): 5% = 2 min (120s) < 3 min (180s) -> threshold is 2 min
        val epDuration = 40 * 60_000L
        assertFalse(ResumePolicy.shouldResume(positionMs = 90_000L, durationMs = epDuration))
        assertEquals(WatchStatus.UNWATCHED, ResumePolicy.watchStatus(90_000L, epDuration))
        assertTrue(ResumePolicy.shouldResume(positionMs = 120_000L, durationMs = epDuration))
        assertEquals(WatchStatus.IN_PROGRESS, ResumePolicy.watchStatus(120_000L, epDuration))

        // 2-hour movie (7,200,000 ms): 5% = 6 min > 3 min (180s) -> threshold is 3 min (first reached!)
        val movieDuration = 120 * 60_000L
        assertFalse(ResumePolicy.shouldResume(positionMs = 179_000L, durationMs = movieDuration))
        assertTrue(ResumePolicy.shouldResume(positionMs = 180_000L, durationMs = movieDuration))
        assertEquals(WatchStatus.IN_PROGRESS, ResumePolicy.watchStatus(180_000L, movieDuration))

        // 94.9% -> still IN_PROGRESS; 95.0% -> COMPLETED (green bar, no resume!)
        assertTrue(ResumePolicy.shouldResume(positionMs = 949_000L, durationMs = 1_000_000L))
        assertEquals(WatchStatus.IN_PROGRESS, ResumePolicy.watchStatus(949_000L, 1_000_000L))
        assertFalse(ResumePolicy.shouldResume(positionMs = 950_000L, durationMs = 1_000_000L))
        assertTrue(ResumePolicy.isCompleted(positionMs = 950_000L, durationMs = 1_000_000L))
        assertEquals(WatchStatus.COMPLETED, ResumePolicy.watchStatus(950_000L, 1_000_000L))
    }

    @Test
    fun historyCodec_roundTripsEscapedFieldsAndTracks() {
        val original = listOf(
            PlaybackRecord(
                mediaKey = "/storage/emulated/0/Movies/Film\tSpécial\\Été.mkv",
                uriString = "content://media/external/video/media/42",
                filePath = "/storage/emulated/0/Movies/Film\tSpécial\\Été.mkv",
                title = "Film Spécial Été",
                positionMs = 1_234_567L,
                durationMs = 5_000_000L,
                lastPlayedAt = 1_700_000_000L,
                audioTrackId = 2,
                subtitleTrackId = 4,
                subtitleDelayMs = -200L,
            )
        )
        val encoded = HistoryCodec.encode(original)
        val decoded = HistoryCodec.decode(encoded)
        assertEquals(1, decoded.size)
        assertEquals(original.first(), decoded[original.first().mediaKey])
    }

    @Test
    fun historyStore_persistsAndReloadsFromDisk() {
        val tempFile = File.createTempFile("zakiev_hist_test_", ".dat")
        try {
            tempFile.delete()
            val store1 = PlaybackHistoryStore(tempFile)
            val record = PlaybackRecord(
                mediaKey = "movie_1",
                uriString = "file:///movies/a.mkv",
                filePath = "/movies/a.mkv",
                title = "Interstellar",
                positionMs = 600_000L,
                durationMs = 7_200_000L,
                lastPlayedAt = 123456789L,
            )
            store1.saveRecord(record)
            store1.saveRecord(
                record.copy(
                    mediaKey = "remote:abc",
                    uriString = "http://192.168.1.5:8765/api/stream/abc?token=secret",
                )
            )

            val store2 = PlaybackHistoryStore(tempFile)
            assertEquals(record, store2.getRecord("movie_1"))
            assertEquals("http://192.168.1.5:8765/api/stream/abc", store2.getRecord("remote:abc")?.uriString)
            assertEquals(600_000L, ResumePolicy.computeResumePosition(store2.getRecord("movie_1")))

            store2.removeRemoteRecords()
            assertEquals(null, store2.getRecord("remote:abc"))
            assertEquals(record, store2.getRecord("movie_1"))

            // Mark as watched -> COMPLETED, no resume
            store2.markAsWatched(
                mediaKey = "movie_1",
                uriString = "file:///movies/a.mkv",
                filePath = "/movies/a.mkv",
                title = "Interstellar",
                durationMs = 7_200_000L,
            )
            val watched = store2.getRecord("movie_1")!!
            assertTrue(ResumePolicy.isCompleted(watched.positionMs, watched.durationMs))
            assertEquals(WatchStatus.COMPLETED, ResumePolicy.watchStatus(watched.positionMs, watched.durationMs))
            assertEquals(0L, ResumePolicy.computeResumePosition(watched))
        } finally {
            tempFile.delete()
        }
    }
}
