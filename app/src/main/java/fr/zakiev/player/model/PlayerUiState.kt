package fr.zakiev.player.model

import androidx.annotation.StringRes
import fr.zakiev.player.R
import fr.zakiev.player.util.ChapterMarkerDetector
import fr.zakiev.player.util.DetectedPlaybackMarkers
import fr.zakiev.player.util.MediaChapter
import org.videolan.libvlc.MediaPlayer

enum class SleepTimerOption(val minutes: Int?) {
    OFF(null),
    MIN_15(15),
    MIN_30(30),
    MIN_45(45),
    MIN_60(60),
    END_OF_VIDEO(-1),
    CUSTOM(null);

    val isActive: Boolean
        get() = this != OFF
}

data class TrackOption(
    val id: Int,
    val name: String,
    val isSelected: Boolean,
    val isExternal: Boolean = false,
)

enum class VideoScaleMode(
    val label: String,
    val subtitle: String,
    @param:StringRes val labelRes: Int,
    @param:StringRes val subtitleRes: Int,
) {
    FIT("Adapter", "Image entière sans rognage", R.string.scale_fit_label, R.string.scale_fit_sub),
    FILL("Remplir (Plein écran)", "Zoom proportionnel aux 4 bords sans déformer", R.string.scale_fill_label, R.string.scale_fill_sub),
    STRETCH("Étirer", "Étire jusqu'aux bords (peut déformer)", R.string.scale_stretch_label, R.string.scale_stretch_sub),
    RATIO_16_9("16:9", "Force le format 16:9", R.string.scale_16_9_label, R.string.scale_16_9_sub),
    RATIO_4_3("4:3", "Force le format 4:3", R.string.scale_4_3_label, R.string.scale_4_3_sub),
    ORIGINAL("Original", "Résolution native (1:1)", R.string.scale_original_label, R.string.scale_original_sub);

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
    val isSeriesPlaylist: Boolean = false,
    val autoPlayNextEpisode: Boolean = true,
    val chapters: List<MediaChapter> = emptyList(),
    val playbackMarkers: DetectedPlaybackMarkers = DetectedPlaybackMarkers(),
    val sleepTimerOption: SleepTimerOption = SleepTimerOption.OFF,
    val sleepTimerCustomMinutes: Int? = null,
    val sleepTimerRemainingMs: Long? = null,
    val sleepTimerEndedPlayback: Boolean = false,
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

    val previousAvailablePlaylistIndex: Int?
        get() {
            if (currentPlaylistIndex <= 0) return null
            for (i in (currentPlaylistIndex - 1) downTo 0) {
                if (playlist[i].isAvailable) return i
            }
            return null
        }

    val nextAvailablePlaylistIndex: Int?
        get() {
            if (currentPlaylistIndex < 0) return null
            for (i in (currentPlaylistIndex + 1) until playlist.size) {
                if (playlist[i].isAvailable) return i
            }
            return null
        }

    val hasPreviousInPlaylist: Boolean
        get() = previousAvailablePlaylistIndex != null

    val hasNextInPlaylist: Boolean
        get() = nextAvailablePlaylistIndex != null

    val nextPlaylistItem: PlaylistItem?
        get() = nextAvailablePlaylistIndex?.let { playlist.getOrNull(it) }

    val previousPlaylistItem: PlaylistItem?
        get() = previousAvailablePlaylistIndex?.let { playlist.getOrNull(it) }

    val canAutoPlayNext: Boolean
        get() = isSeriesPlaylist && autoPlayNextEpisode && hasNextInPlaylist && !sleepTimerEndedPlayback

    val nextEpisodePromptStartMs: Long?
        get() = if (isSeriesPlaylist && hasNextInPlaylist) {
            ChapterMarkerDetector.nextEpisodePromptStartMs(durationMs, playbackMarkers)
        } else {
            null
        }

    val isHorizontalVideo: Boolean
        get() = hasKnownVideoDimensions && videoWidth > videoHeight
}
