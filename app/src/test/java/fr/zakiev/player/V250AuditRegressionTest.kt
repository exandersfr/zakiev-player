package fr.zakiev.player

import fr.zakiev.player.data.HistoryCodec
import fr.zakiev.player.data.PlaybackHistoryStore
import fr.zakiev.player.model.PlaybackRecord
import fr.zakiev.player.model.RemoteMediaItem
import fr.zakiev.player.util.NetBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress

class V250AuditRegressionTest {

    @Test
    fun resolvePrivateLanUrl_rewritesPrivateHostnameAndBlocksPublicDnsHijack() {
        val privateResolved = NetBounds.resolvePrivateLanUrl(
            "http://monpc.lan:8765/api/library?foo=1",
            resolver = { arrayOf(InetAddress.getByName("192.168.1.42")) },
        )
        assertEquals("http://192.168.1.42:8765/api/library?foo=1", privateResolved)

        val hijacked = NetBounds.resolvePrivateLanUrl(
            "http://monpc.lan:8765/api/auth",
            resolver = { arrayOf(InetAddress.getByName("93.184.216.34")) },
        )
        assertNull("Public IP from hijacked .lan DNS must be rejected", hijacked)

        val mixedHijack = NetBounds.resolvePrivateLanUrl(
            "http://monpc.local:8765/api/auth",
            resolver = {
                arrayOf(
                    InetAddress.getByName("192.168.1.42"),
                    InetAddress.getByName("8.8.8.8"),
                )
            },
        )
        assertNull("Mixed private + public DNS response must be rejected", mixedHijack)

        val literal = NetBounds.resolvePrivateLanUrl("http://192.168.1.10:8765/api/ping")
        assertEquals("http://192.168.1.10:8765/api/ping", literal)
    }

    @Test
    fun historyStore_keepsLocalAndRemoteCapsSeparate() {
        val records = mutableListOf<PlaybackRecord>()
        for (i in 1..150) {
            records += PlaybackRecord(
                mediaKey = "/storage/emulated/0/Movies/local_$i.mp4",
                uriString = "file:///storage/emulated/0/Movies/local_$i.mp4",
                filePath = "/storage/emulated/0/Movies/local_$i.mp4",
                title = "Local $i",
                positionMs = 60_000L,
                durationMs = 300_000L,
                lastPlayedAt = 1_000L + i,
            )
        }
        for (i in 1..250) {
            records += PlaybackRecord(
                mediaKey = "remote:item_$i",
                uriString = "http://192.168.1.24:8765/api/stream/item_$i",
                filePath = null,
                title = "Remote $i",
                positionMs = 60_000L,
                durationMs = 300_000L,
                lastPlayedAt = 10_000_000L + i,
            )
        }
        val trimmed = HistoryCodec.trimSeparateCaps(records)
        val localCount = trimmed.count { !it.mediaKey.startsWith("remote:") }
        val remoteCount = trimmed.count { it.mediaKey.startsWith("remote:") }
        assertEquals(150, localCount)
        assertEquals(HistoryCodec.MAX_REMOTE_RECORDS, remoteCount)
    }

    @Test
    fun reconcileRemoteProgress_compensatesClockSkewAndPreservesTrackPrefsOnReset() {
        val tmp = File.createTempFile("zakiev_hist_test_", ".tsv").apply { deleteOnExit() }
        val store = PlaybackHistoryStore(tmp)
        val nowMs = System.currentTimeMillis()
        // Pretend server clock is 2 hours behind phone clock
        val serverNowSecs = (nowMs / 1000L) - 7200L

        store.saveRecord(
            PlaybackRecord(
                mediaKey = "remote:ep1",
                uriString = "http://192.168.1.24:8765/api/stream/ep1",
                filePath = null,
                title = "Episode 1",
                positionMs = 300_000L,
                durationMs = 1_800_000L,
                lastPlayedAt = nowMs - 60_000L,
                audioTrackId = 2,
                subtitleTrackId = 4,
                subtitleDelayMs = -250L,
            )
        )
        store.saveRecord(
            PlaybackRecord(
                mediaKey = "remote:ep2",
                uriString = "http://192.168.1.24:8765/api/stream/ep2",
                filePath = null,
                title = "Episode 2",
                positionMs = 500_000L,
                durationMs = 1_800_000L,
                lastPlayedAt = nowMs - 60_000L,
                audioTrackId = 3,
                subtitleTrackId = 5,
                subtitleDelayMs = 100L,
            )
        )

        // ep1 updated 5 seconds ago on the skewed server clock -> should win over 60s-old local record!
        // ep2 reset to 0 on server -> should clear positionMs while preserving audio/subtitle track prefs!
        val remoteItems = listOf(
            RemoteMediaItem(
                id = "ep1",
                fileName = "ep1.mkv",
                title = "Episode 1",
                folderName = "Series",
                folderId = "f1",
                sizeBytes = 1000L,
                extension = "MKV",
                isAvailable = true,
                driveLabel = null,
                subtitles = emptyList(),
                tmdb = null,
                progressPositionMs = 900_000L,
                progressDurationMs = 1_800_000L,
                progressUpdatedAtSec = serverNowSecs - 5L,
                addedAtSec = serverNowSecs - 100L,
            ),
            RemoteMediaItem(
                id = "ep2",
                fileName = "ep2.mkv",
                title = "Episode 2",
                folderName = "Series",
                folderId = "f1",
                sizeBytes = 1000L,
                extension = "MKV",
                isAvailable = true,
                driveLabel = null,
                subtitles = emptyList(),
                tmdb = null,
                progressPositionMs = 0L,
                progressDurationMs = 0L,
                progressUpdatedAtSec = 0L,
                addedAtSec = serverNowSecs - 100L,
            ),
        )

        store.reconcileRemoteProgress(remoteItems, "http://192.168.1.24:8765", serverNowSecs)

        val ep1 = store.getRecord("remote:ep1")
        assertNotNull(ep1)
        assertEquals(900_000L, ep1!!.positionMs)
        assertEquals(2, ep1.audioTrackId)
        assertEquals(4, ep1.subtitleTrackId)
        assertEquals(-250L, ep1.subtitleDelayMs)

        val ep2 = store.getRecord("remote:ep2")
        assertNotNull("Reset record with track prefs must be preserved", ep2)
        assertEquals(0L, ep2!!.positionMs)
        assertEquals(3, ep2.audioTrackId)
        assertEquals(5, ep2.subtitleTrackId)
        assertEquals(100L, ep2.subtitleDelayMs)
        assertTrue(tmp.delete() || !tmp.exists())
    }
}
