package fr.zakiev.player.model

data class PlaybackRecord(
    val mediaKey: String,
    val uriString: String,
    val filePath: String?,
    val title: String,
    val positionMs: Long,
    val durationMs: Long,
    val lastPlayedAt: Long,
    val audioTrackId: Int? = null,
    val subtitleTrackId: Int? = null,
    val subtitleDelayMs: Long = 0L,
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    val remainingMs: Long
        get() = (durationMs - positionMs).coerceAtLeast(0L)
}
