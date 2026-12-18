package fr.zakiev.player.model

import android.net.Uri

data class VideoItem(
    val id: Long,
    val uri: Uri,
    val title: String,
    val displayName: String,
    val filePath: String?,
    val folderName: String,
    val folderPath: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val dateModifiedSec: Long,
    val mimeType: String,
    val extension: String,
) {
    val mediaKey: String
        get() = filePath?.takeIf { it.isNotBlank() } ?: uri.toString()

    val resolutionLabel: String?
        get() = when {
            width >= 3800 || height >= 2100 -> "4K"
            width >= 2500 || height >= 1400 -> "1440p"
            width >= 1900 || height >= 1000 -> "1080p"
            width >= 1200 || height >= 700 -> "720p"
            height > 0 -> "${height}p"
            else -> null
        }
}

data class VideoFolder(
    val name: String,
    val path: String,
    val videoCount: Int,
    val totalDurationMs: Long,
    val previewVideo: VideoItem,
)
