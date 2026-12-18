package fr.zakiev.player.data

import android.net.Uri
import fr.zakiev.player.model.PlaylistItem
import fr.zakiev.player.util.NaturalOrderComparator
import fr.zakiev.player.util.UriMetaResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class ResolvedFolderPlaylist(
    val folderName: String,
    val items: List<PlaylistItem>,
    val currentIndex: Int,
)

class FolderPlaylistResolver(
    private val videoScanner: LocalVideoScanner,
) {
    suspend fun resolve(
        currentMediaKey: String,
        currentUri: Uri,
        currentTitle: String,
        currentFilePath: String?,
    ): ResolvedFolderPlaylist = withContext(Dispatchers.IO) {
        // 1. Try cached MediaStore library (avoids re-scanning entire MediaStore on every video open)
        val scanResult = runCatching { videoScanner.getCachedOrScan() }.getOrNull()
        val allVideos = scanResult?.videos.orEmpty()

        val matchedVideo = allVideos.firstOrNull { video ->
            video.mediaKey == currentMediaKey ||
                video.uri == currentUri ||
                (!currentFilePath.isNullOrBlank() && video.filePath == currentFilePath)
        }

        if (matchedVideo != null) {
            val sameFolder = allVideos
                .filter { it.folderPath == matchedVideo.folderPath }
                .sortedWith { a, b -> NaturalOrderComparator.compare(a.displayName, b.displayName) }

            val items = sameFolder.map { v ->
                PlaylistItem(
                    mediaKey = v.mediaKey,
                    uri = v.uri,
                    title = v.title,
                    displayName = v.displayName,
                    filePath = v.filePath,
                    folderName = v.folderName,
                    durationMs = v.durationMs,
                )
            }
            val index = items.indexOfFirst { it.mediaKey == matchedVideo.mediaKey || it.uri == matchedVideo.uri }
                .coerceAtLeast(0)
            return@withContext ResolvedFolderPlaylist(
                folderName = matchedVideo.folderName,
                items = items,
                currentIndex = index,
            )
        }

        // 2. Fallback: direct parent directory scan when filePath is readable
        if (!currentFilePath.isNullOrBlank()) {
            val currentFile = File(currentFilePath)
            val parent = currentFile.parentFile
            if (parent != null && parent.exists() && parent.isDirectory) {
                val siblings = parent.listFiles()
                    ?.filter { child ->
                        child.isFile && child.canRead() &&
                            child.extension.lowercase(Locale.ROOT) in VIDEO_EXTENSIONS
                    }
                    ?.sortedWith { a, b -> NaturalOrderComparator.compare(a.name, b.name) }
                    .orEmpty()

                if (siblings.isNotEmpty()) {
                    val items = siblings.map { f ->
                        PlaylistItem(
                            mediaKey = f.absolutePath,
                            uri = Uri.fromFile(f),
                            title = UriMetaResolver.stripExtension(f.name),
                            displayName = f.name,
                            filePath = f.absolutePath,
                            folderName = parent.name,
                            durationMs = 0L,
                        )
                    }
                    val index = items.indexOfFirst { it.filePath == currentFile.absolutePath }
                        .coerceAtLeast(0)
                    return@withContext ResolvedFolderPlaylist(
                        folderName = parent.name,
                        items = items,
                        currentIndex = index,
                    )
                }
            }
        }

        // 3. Single-item fallback (e.g. isolated SAF document)
        val fallbackItem = PlaylistItem(
            mediaKey = currentMediaKey,
            uri = currentUri,
            title = currentTitle,
            displayName = currentTitle,
            filePath = currentFilePath,
            folderName = currentFilePath?.let { File(it).parentFile?.name }.orEmpty(),
            durationMs = 0L,
        )
        ResolvedFolderPlaylist(
            folderName = fallbackItem.folderName,
            items = listOf(fallbackItem),
            currentIndex = 0,
        )
    }

    companion object {
        private val VIDEO_EXTENSIONS = setOf(
            "mp4", "mkv", "webm", "avi", "mov", "m4v", "ts", "m2ts", "flv", "3gp", "mpg", "mpeg", "wmv",
        )
    }
}
