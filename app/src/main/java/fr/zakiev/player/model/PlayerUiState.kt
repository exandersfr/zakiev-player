package fr.zakiev.player.model

import org.videolan.libvlc.MediaPlayer

data class TrackOption(
    val id: Int,
    val name: String,
    val isSelected: Boolean,
    val isExternal: Boolean = false,
)

enum class VideoScaleMode(
    val label: String,
    val subtitle: String,
) {
    FIT("Adapter", "Image entière sans rognage"),
    FILL("Remplir (Plein écran)", "Zoom proportionnel aux 4 bords sans déformer"),
    STRETCH("Étirer", "Étire jusqu'aux bords (peut déformer)"),
    RATIO_16_9("16:9", "Force le format 16:9"),
    RATIO_4_3("4:3", "Force le format 4:3"),
    ORIGINAL("Original", "Résolution native (1:1)");

    fun toVlcScaleType(): MediaPlayer.ScaleType = when (this) {
        FIT -> MediaPlayer.ScaleType.SURFACE_BEST_FIT
        FILL -> MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
        STRETCH -> MediaPlayer.ScaleType.SURFACE_FILL
        RATIO_16_9 -> MediaPlayer.ScaleType.SURFACE_16_9
        RATIO_4_3 -> MediaPlayer.ScaleType.SURFACE_4_3
        ORIGINAL -> MediaPlayer.ScaleType.SURFACE_ORIGINAL
    }

    fun next(): VideoScaleMode {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }
}

data class PlayerUiState(
    val hasMedia: Boolean = false,
    val mediaKey: String = "",
    val title: String = "",
    val uriString: String = "",
    val filePath: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isEnded: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val videoWidth: Int = 16,
    val videoHeight: Int = 9,
    val hasKnownVideoDimensions: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val isTempFastSpeed: Boolean = false,
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList(),
    val activeAudioTrackId: Int = -1,
    val activeSubtitleTrackId: Int = -1,
    val subtitleDelayMs: Long = 0L,
    val scaleMode: VideoScaleMode = VideoScaleMode.FIT,
    val manualZoomEnabled: Boolean = false,
    val manualZoomFactor: Float = 1.0f,
    val autoPipEnabled: Boolean = true,
    val folderName: String = "",
    val playlist: List<PlaylistItem> = emptyList(),
    val currentPlaylistIndex: Int = -1,
    val resumedFromMs: Long? = null,
    val statusBanner: String? = null,
    val errorMessage: String? = null,
) {
    val effectiveSpeed: Float
        get() = if (isTempFastSpeed) 2.0f else playbackSpeed

    val progressFraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    val hasMultipleEpisodes: Boolean
        get() = playlist.size > 1

    val hasPreviousInPlaylist: Boolean
        get() = currentPlaylistIndex > 0

    val hasNextInPlaylist: Boolean
        get() = currentPlaylistIndex >= 0 && currentPlaylistIndex < playlist.lastIndex

    val nextPlaylistItem: PlaylistItem?
        get() = if (hasNextInPlaylist) playlist[currentPlaylistIndex + 1] else null

    val previousPlaylistItem: PlaylistItem?
        get() = if (hasPreviousInPlaylist) playlist[currentPlaylistIndex - 1] else null

    val isHorizontalVideo: Boolean
        get() = hasKnownVideoDimensions && videoWidth > videoHeight
}
