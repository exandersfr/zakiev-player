package fr.zakiev.player.data

import fr.zakiev.player.model.PlaybackRecord
import fr.zakiev.player.model.RemoteMediaItem
import fr.zakiev.player.util.NetBounds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

enum class WatchStatus {
    UNWATCHED,
    IN_PROGRESS,
    COMPLETED,
}

object ResumePolicy {
    const val MIN_RESUME_FRACTION = 0.05f         // 5% of video duration
    const val MIN_RESUME_MS = 180_000L            // 3 minutes
    const val COMPLETED_THRESHOLD_FRACTION = 0.95f // 95% watched -> completed (green bar)

    /**
     * Effective start threshold before Netflix-style resume & red progress bar activate:
     * whichever is reached first between 5% of video duration and 3 minutes.
     */
    fun startThresholdMs(durationMs: Long): Long {
        if (durationMs <= 0L) return MIN_RESUME_MS
        val fivePercentMs = (durationMs.toDouble() * MIN_RESUME_FRACTION.toDouble()).toLong()
        return minOf(fivePercentMs, MIN_RESUME_MS).coerceAtLeast(1_000L)
    }

    fun isCompleted(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L || positionMs <= 0L) return false
        return (positionMs.toDouble() / durationMs.toDouble()) >= COMPLETED_THRESHOLD_FRACTION.toDouble()
    }

    fun shouldResume(positionMs: Long, durationMs: Long): Boolean {
        if (positionMs <= 0L) return false
        if (isCompleted(positionMs, durationMs)) return false
        return positionMs >= startThresholdMs(durationMs)
    }

    fun watchStatus(positionMs: Long, durationMs: Long): WatchStatus = when {
        isCompleted(positionMs, durationMs) -> WatchStatus.COMPLETED
        shouldResume(positionMs, durationMs) -> WatchStatus.IN_PROGRESS
        else -> WatchStatus.UNWATCHED
    }

    fun progressFraction(positionMs: Long, durationMs: Long): Float =
        if (durationMs > 0L && positionMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    fun computeResumePosition(record: PlaybackRecord?): Long {
        if (record == null) return 0L
        return if (shouldResume(record.positionMs, record.durationMs)) {
            record.positionMs
        } else {
            0L
        }
    }
}

/**
 * Pure-Kotlin serializer/deserializer for PlaybackRecord persistence without Android JSON stubs.
 */
object HistoryCodec {
    private const val HEADER = "ZAKIEV_HISTORY_V1"
    const val MAX_LOCAL_RECORDS = 200
    const val MAX_REMOTE_RECORDS = 200

    /** Applies separate retention caps for local vs remote Bridge records (`DAT-01`). */
    fun trimSeparateCaps(records: Collection<PlaybackRecord>): List<PlaybackRecord> {
        val local = records.filter { !it.mediaKey.startsWith("remote:") }
            .sortedByDescending { it.lastPlayedAt }
            .take(MAX_LOCAL_RECORDS)
        val remote = records.filter { it.mediaKey.startsWith("remote:") }
            .sortedByDescending { it.lastPlayedAt }
            .take(MAX_REMOTE_RECORDS)
        return (local + remote).sortedByDescending { it.lastPlayedAt }
    }

    fun encode(records: Collection<PlaybackRecord>): String {
        val sb = StringBuilder()
        sb.append(HEADER).append('\n')
        trimSeparateCaps(records).forEach { r ->
            sb.append(escape(r.mediaKey)).append('\t')
                .append(escape(r.uriString)).append('\t')
                .append(escape(r.filePath.orEmpty())).append('\t')
                .append(escape(r.title)).append('\t')
                .append(r.positionMs).append('\t')
                .append(r.durationMs).append('\t')
                .append(r.lastPlayedAt).append('\t')
                .append(r.audioTrackId?.toString().orEmpty()).append('\t')
                .append(r.subtitleTrackId?.toString().orEmpty()).append('\t')
                .append(r.subtitleDelayMs)
                .append('\n')
        }
        return sb.toString()
    }

    fun decode(raw: String): Map<String, PlaybackRecord> {
        val lines = raw.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isEmpty() || lines.first().trim() != HEADER) return emptyMap()
        val result = LinkedHashMap<String, PlaybackRecord>()
        for (i in 1 until lines.size) {
            val parts = lines[i].split('\t')
            if (parts.size < 7) continue
            val mediaKey = unescape(parts[0])
            if (mediaKey.isBlank()) continue
            val record = PlaybackRecord(
                mediaKey = mediaKey,
                uriString = unescape(parts[1]),
                filePath = unescape(parts[2]).takeIf { it.isNotBlank() },
                title = unescape(parts[3]),
                positionMs = parts[4].toLongOrNull() ?: 0L,
                durationMs = parts[5].toLongOrNull() ?: 0L,
                lastPlayedAt = parts[6].toLongOrNull() ?: 0L,
                audioTrackId = parts.getOrNull(7)?.toIntOrNull(),
                subtitleTrackId = parts.getOrNull(8)?.toIntOrNull(),
                subtitleDelayMs = parts.getOrNull(9)?.toLongOrNull() ?: 0L,
            )
            result[mediaKey] = record
        }
        return result
    }

    private fun escape(value: String): String =
        value.replace("\\", "\\\\")
            .replace("\t", "\\t")
            .replace("\n", "\\n")
            .replace("\r", "\\r")

    private fun unescape(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (value[i + 1]) {
                    't' -> sb.append('\t')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    '\\' -> sb.append('\\')
                    else -> sb.append(value[i + 1])
                }
                i += 2
            } else {
                sb.append(ch)
                i += 1
            }
        }
        return sb.toString()
    }
}

class PlaybackHistoryStore(private val storageFile: File) {
    private val lock = Any()
    private val _records = MutableStateFlow<Map<String, PlaybackRecord>>(loadFromDisk())
    val records: StateFlow<Map<String, PlaybackRecord>> = _records.asStateFlow()

    fun getRecord(mediaKey: String): PlaybackRecord? = _records.value[mediaKey]

    fun recentRecords(limit: Int = 20): List<PlaybackRecord> =
        _records.value.values
            .sortedByDescending { it.lastPlayedAt }
            .take(limit)

    fun saveRecord(record: PlaybackRecord) {
        synchronized(lock) {
            val cleanKey = NetBounds.stripQueryAndFragmentIfHttp(record.mediaKey)
            val cleanRecord = record.copy(
                mediaKey = cleanKey,
                uriString = NetBounds.stripQueryAndFragmentIfHttp(record.uriString),
            )
            val updated = LinkedHashMap(_records.value)
            updated[cleanRecord.mediaKey] = cleanRecord
            val trimmed = HistoryCodec.trimSeparateCaps(updated.values)
                .associateBy { it.mediaKey }
            _records.value = trimmed
            persistToDisk(trimmed.values)
        }
    }

    fun updateTrackPreferences(
        mediaKey: String,
        audioTrackId: Int? = null,
        subtitleTrackId: Int? = null,
        subtitleDelayMs: Long? = null,
    ) {
        synchronized(lock) {
            val existing = _records.value[mediaKey] ?: return
            val updatedRecord = existing.copy(
                audioTrackId = audioTrackId ?: existing.audioTrackId,
                subtitleTrackId = subtitleTrackId ?: existing.subtitleTrackId,
                subtitleDelayMs = subtitleDelayMs ?: existing.subtitleDelayMs,
                lastPlayedAt = System.currentTimeMillis(),
            )
            val updated = LinkedHashMap(_records.value)
            updated[mediaKey] = updatedRecord
            _records.value = updated
            persistToDisk(updated.values)
        }
    }

    fun removeRecord(mediaKey: String) {
        synchronized(lock) {
            if (!_records.value.containsKey(mediaKey)) return
            val updated = LinkedHashMap(_records.value)
            updated.remove(mediaKey)
            _records.value = updated
            persistToDisk(updated.values)
        }
    }

    fun markAsWatched(
        mediaKey: String,
        uriString: String,
        filePath: String?,
        title: String,
        durationMs: Long,
    ) {
        synchronized(lock) {
            val existing = _records.value[mediaKey]
            val effectiveDuration = durationMs.takeIf { it > 0L }
                ?: existing?.durationMs?.takeIf { it > 0L }
                ?: 60_000L
            val record = PlaybackRecord(
                mediaKey = NetBounds.stripQueryAndFragmentIfHttp(mediaKey),
                uriString = NetBounds.stripQueryAndFragmentIfHttp(uriString),
                filePath = filePath ?: existing?.filePath,
                title = title.ifBlank { existing?.title.orEmpty() },
                positionMs = effectiveDuration,
                durationMs = effectiveDuration,
                lastPlayedAt = System.currentTimeMillis(),
                audioTrackId = existing?.audioTrackId,
                subtitleTrackId = existing?.subtitleTrackId,
                subtitleDelayMs = existing?.subtitleDelayMs ?: 0L,
            )
            val updated = LinkedHashMap(_records.value)
            updated[mediaKey] = record
            val trimmed = HistoryCodec.trimSeparateCaps(updated.values)
                .associateBy { it.mediaKey }
            _records.value = trimmed
            persistToDisk(trimmed.values)
        }
    }

    fun removeRemoteRecords() {
        synchronized(lock) {
            val filtered = _records.value.filterKeys { !it.startsWith("remote:") }
            if (filtered.size == _records.value.size) return
            _records.value = filtered
            persistToDisk(filtered.values)
        }
    }

    /**
     * Reconciles local cached remote progress records with fresh progress from Zakiev Bridge
     * so multi-device playback (PC / TV / phone) and remote "Mark watched" / "Reset" stay in sync.
     * Uses optional [serverTimeSecs] to compensate PC <-> phone clock skew (`DAT-02`) and preserves
     * user track preferences when the server resets progress.
     */
    fun reconcileRemoteProgress(
        items: List<RemoteMediaItem>,
        baseUrl: String,
        serverTimeSecs: Long = 0L,
    ) {
        if (items.isEmpty()) return
        synchronized(lock) {
            val nowMs = System.currentTimeMillis()
            val clockOffsetMs = if (serverTimeSecs > 0L) nowMs - (serverTimeSecs * 1000L) else 0L
            val updated = LinkedHashMap(_records.value)
            var changed = false

            for (item in items) {
                val key = item.mediaKey
                val local = updated[key]
                val remotePos = item.progressPositionMs
                val remoteDur = item.progressDurationMs
                val remoteUpdatedLocalMs = if (item.progressUpdatedAtSec > 0L) {
                    (item.progressUpdatedAtSec * 1000L + clockOffsetMs).coerceAtLeast(1L)
                } else {
                    0L
                }

                if (remotePos > 0L && remoteDur > 0L) {
                    val remoteIsNewer = local == null ||
                        (remoteUpdatedLocalMs > 0L && remoteUpdatedLocalMs > local.lastPlayedAt) ||
                        (remoteUpdatedLocalMs == 0L && remotePos > local.positionMs)
                    if (remoteIsNewer) {
                        val uriStr = if (baseUrl.isNotBlank()) item.streamUrl(baseUrl, null) else key
                        val merged = PlaybackRecord(
                            mediaKey = key,
                            uriString = NetBounds.stripQueryAndFragmentIfHttp(uriStr),
                            filePath = null,
                            title = item.displayTitle,
                            positionMs = remotePos,
                            durationMs = remoteDur,
                            lastPlayedAt = if (remoteUpdatedLocalMs > 0L) remoteUpdatedLocalMs else nowMs,
                            audioTrackId = local?.audioTrackId,
                            subtitleTrackId = local?.subtitleTrackId,
                            subtitleDelayMs = local?.subtitleDelayMs ?: 0L,
                        )
                        if (local == null ||
                            local.positionMs != merged.positionMs ||
                            local.durationMs != merged.durationMs ||
                            local.lastPlayedAt != merged.lastPlayedAt
                        ) {
                            updated[key] = merged
                            changed = true
                        }
                    }
                } else if (local != null && local.positionMs > 0L && (nowMs - local.lastPlayedAt) > 15_000L) {
                    // Server reports progress cleared/reset -> reflect it locally while keeping track prefs (`DAT-02`)
                    val hasTrackPrefs = local.audioTrackId != null ||
                        local.subtitleTrackId != null ||
                        local.subtitleDelayMs != 0L
                    if (hasTrackPrefs) {
                        updated[key] = local.copy(positionMs = 0L, lastPlayedAt = nowMs)
                    } else {
                        updated.remove(key)
                    }
                    changed = true
                }
            }

            if (changed) {
                val trimmed = HistoryCodec.trimSeparateCaps(updated.values)
                    .associateBy { it.mediaKey }
                _records.value = trimmed
                persistToDisk(trimmed.values)
            }
        }
    }

    private fun loadFromDisk(): Map<String, PlaybackRecord> {
        if (!storageFile.exists()) return emptyMap()
        return runCatching {
            HistoryCodec.decode(storageFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyMap())
    }

    private fun persistToDisk(values: Collection<PlaybackRecord>) {
        runCatching {
            storageFile.parentFile?.mkdirs()
            val tempFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tempFile.writeText(HistoryCodec.encode(values), Charsets.UTF_8)
            if (!tempFile.renameTo(storageFile)) {
                tempFile.copyTo(storageFile, overwrite = true)
                tempFile.delete()
            }
        }
    }
}
