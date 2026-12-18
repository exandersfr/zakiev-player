package fr.zakiev.player

import fr.zakiev.player.data.HistoryCodec
import fr.zakiev.player.data.PlaybackHistoryStore
import fr.zakiev.player.data.ResumePolicy
import fr.zakiev.player.model.PlaybackRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlaybackHistoryStoreTest {

    @Test
    fun resumePolicy_respectsStartAndEndThresholds() {
        assertFalse(ResumePolicy.shouldResume(positionMs = 3_000L, durationMs = 600_000L))
        assertTrue(ResumePolicy.shouldResume(positionMs = 45_000L, durationMs = 600_000L))
        // Within last 15s -> completed, do not resume
        assertFalse(ResumePolicy.shouldResume(positionMs = 590_000L, durationMs = 600_000L))
        // Over 96% watched -> completed, do not resume
        assertFalse(ResumePolicy.shouldResume(positionMs = 970_000L, durationMs = 1_000_000L))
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
        } finally {
            tempFile.delete()
        }
    }
}
