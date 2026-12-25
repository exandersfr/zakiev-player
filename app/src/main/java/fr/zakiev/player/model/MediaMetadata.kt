package fr.zakiev.player.model

import android.net.Uri
import fr.zakiev.player.util.AppLanguageManager
import java.util.Locale

data class MediaMetadata(
    val mediaKey: String,
    val tmdbId: Int,
    val isEpisode: Boolean,
    val title: String,
    val originalTitle: String? = null,
    val episodeTitle: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val year: String? = null,
    val rating: Double? = null,
    val runtimeMinutes: Int? = null,
    val genres: List<String> = emptyList(),
    val overview: String = "",
    val director: String? = null,
    val cast: List<String> = emptyList(),
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val stillUrl: String? = null,
    val fetchedAt: Long = System.currentTimeMillis(),
) {
    val episodeCode: String?
        get() = if (isEpisode && seasonNumber != null && episodeNumber != null) {
            String.format(Locale.US, "S%02dE%02d", seasonNumber, episodeNumber)
        } else {
            null
        }

    val playerDisplayTitle: String
        get() = when {
            isEpisode && episodeCode != null && !episodeTitle.isNullOrBlank() ->
                "$title • $episodeCode - $episodeTitle"
            isEpisode && episodeCode != null ->
                "$title • $episodeCode"
            else -> title
        }

    val drawerEpisodeTitle: String
        get() = when {
            isEpisode && episodeNumber != null && !episodeTitle.isNullOrBlank() ->
                String.format(Locale.US, "E%02d • %s", episodeNumber, episodeTitle)
            isEpisode && episodeCode != null -> "$episodeCode • $title"
            else -> title
        }

    val formattedRating: String?
        get() = rating?.takeIf { it > 0.0 }?.let(::formatRating)

    companion object {
        fun formatRating(value: Double): String {
            val lang = AppLanguageManager.effectiveFormatLanguageCode()
            val locale = when (lang) {
                "fr" -> Locale.FRANCE
                "de" -> Locale.GERMANY
                "it" -> Locale.ITALY
                "es" -> Locale.forLanguageTag("es-ES")
                "pt" -> Locale.forLanguageTag("pt-BR")
                else -> Locale.US
            }
            return String.format(locale, "%.1f", value)
        }
    }

    val preferredLandscapeImageUrl: String?
        get() = stillUrl ?: backdropUrl ?: posterUrl

    val preferredCardImageUrl: String?
        get() = backdropUrl ?: stillUrl ?: posterUrl

    val preferredPosterImageUrl: String?
        get() = posterUrl ?: backdropUrl ?: stillUrl
}

data class PlaylistItem(
    val mediaKey: String,
    val uri: Uri,
    val title: String,
    val displayName: String,
    val filePath: String?,
    val folderName: String,
    val durationMs: Long,
    val isAvailable: Boolean = true,
    val driveLabel: String? = null,
    val remoteSubtitleUrls: List<Pair<String, String>> = emptyList(),
    val remoteSubtitles: List<RemoteSubtitleItem> = emptyList(),
    val remoteItemId: String? = null,
    val remoteProgressPositionMs: Long = 0L,
    val remoteProgressDurationMs: Long = 0L,
    val remoteProgressUpdatedAtSec: Long = 0L,
)
