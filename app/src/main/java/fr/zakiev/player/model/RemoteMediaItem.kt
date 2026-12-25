package fr.zakiev.player.model

import android.net.Uri
import java.net.URLEncoder

data class ServerConnectionConfig(
    val baseUrl: String = "",
    val hasPin: Boolean = false,
    val serverName: String = "",
    val serverId: String = "",
    val persistentSession: Boolean = false,
) {
    val isConfigured: Boolean
        get() = baseUrl.isNotBlank()
}

data class DiscoveredServer(
    val host: String,
    val port: Int,
    val serverName: String,
    val version: String,
    val requiresPin: Boolean,
    val serverId: String = "",
    val apiVersion: Int = 1,
    val minClientApiVersion: Int = 1,
) {
    val baseUrl: String
        get() = "http://$host:$port"
}

data class ServerPingInfo(
    val serverName: String,
    val version: String,
    val requiresPin: Boolean,
    val totalItems: Int,
    val onlineItems: Int,
    val offlineItems: Int,
    val serverId: String = "",
    val apiVersion: Int = 1,
    val minClientApiVersion: Int = 1,
)

data class RemoteSubtitleItem(
    val index: Int,
    val name: String,
    val extension: String,
)

data class RemoteMediaItem(
    val id: String,
    val fileName: String,
    val title: String,
    val folderName: String,
    val folderId: String,
    val sizeBytes: Long,
    val extension: String,
    val isAvailable: Boolean,
    val driveLabel: String?,
    val subtitles: List<RemoteSubtitleItem>,
    val tmdb: MediaMetadata?,
    val progressPositionMs: Long = 0L,
    val progressDurationMs: Long = 0L,
    val progressUpdatedAtSec: Long = 0L,
    val addedAtSec: Long = 0L,
) {
    val mediaKey: String
        get() = "remote:$id"

    val displayTitle: String
        get() = tmdb?.playerDisplayTitle ?: title

    val progressFraction: Float
        get() = if (progressDurationMs > 0L) {
            (progressPositionMs.toFloat() / progressDurationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    fun streamUrl(baseUrl: String, streamToken: String?): String {
        val cleanBase = baseUrl.trimEnd('/')
        val suffix = if (!streamToken.isNullOrBlank()) {
            "?token=${URLEncoder.encode(streamToken, "UTF-8")}"
        } else {
            ""
        }
        return "$cleanBase/api/stream/$id$suffix"
    }

    fun subtitleUrls(baseUrl: String): List<Pair<String, String>> {
        val cleanBase = baseUrl.trimEnd('/')
        return subtitles.map { sub ->
            sub.name to "$cleanBase/api/subtitles/$id/${sub.index}"
        }
    }

    fun toPlaylistItem(baseUrl: String): PlaylistItem = PlaylistItem(
        mediaKey = mediaKey,
        uri = Uri.parse(streamUrl(baseUrl, null)),
        title = displayTitle,
        displayName = fileName,
        filePath = null,
        folderName = folderName,
        durationMs = progressDurationMs.takeIf { it > 0L }
            ?: (tmdb?.runtimeMinutes?.let { it * 60_000L } ?: 0L),
        isAvailable = isAvailable,
        driveLabel = driveLabel,
        remoteSubtitleUrls = subtitleUrls(baseUrl),
        remoteSubtitles = subtitles,
        remoteItemId = id,
        remoteProgressPositionMs = progressPositionMs,
        remoteProgressDurationMs = progressDurationMs,
        remoteProgressUpdatedAtSec = progressUpdatedAtSec,
    )
}
