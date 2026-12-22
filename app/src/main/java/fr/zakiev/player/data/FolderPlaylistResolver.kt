package fr.zakiev.player.data

import android.net.Uri
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.model.PlaylistItem
import fr.zakiev.player.model.VideoItem
import fr.zakiev.player.ui.library.CatalogGrouper
import fr.zakiev.player.ui.library.LocalCatalogEntry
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
    val isSeries: Boolean = false,
)

class FolderPlaylistResolver(
    private val videoScanner: LocalVideoScanner,
    private val metadataProvider: () -> Map<String, MediaMetadata> = { emptyMap() },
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

        resolveFromLibrary(
            allVideos = allVideos,
            metadataMap = metadataProvider(),
            currentMediaKey = currentMediaKey,
            currentUri = currentUri,
            currentFilePath = currentFilePath,
        )?.let { return@withContext it }

        // 2. Fallback: direct parent directory scan when filePath is readable (non-series folder browsing)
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
                        isSeries = false,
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
            isSeries = false,
        )
    }

    companion object {
        private val VIDEO_EXTENSIONS = setOf(
            "mp4", "mkv", "webm", "avi", "mov", "m4v", "ts", "m2ts", "flv", "3gp", "mpg", "mpeg", "wmv",
        )

        /**
         * Pure library playlist resolver:
         * - If the target video belongs to a TV series, builds a full cross-season playlist
         *   (S01E01 -> S01E10 -> S02E01 ...) with isSeries = true.
         * - Otherwise returns the single movie/video with isSeries = false so movies never auto-chain.
         */
        fun resolveFromLibrary(
            allVideos: List<VideoItem>,
            metadataMap: Map<String, MediaMetadata>,
            currentMediaKey: String,
            currentUri: Uri?,
            currentFilePath: String?,
        ): ResolvedFolderPlaylist? {
            val matchedVideo = allVideos.firstOrNull { video ->
                video.mediaKey == currentMediaKey ||
                    (currentUri != null && video.uri == currentUri) ||
                    (!currentFilePath.isNullOrBlank() && video.filePath == currentFilePath)
            } ?: return null

            val grouped = CatalogGrouper.groupLocal(allVideos, metadataMap)
            for (entry in grouped) {
                if (entry is LocalCatalogEntry.Series) {
                    val allEpisodes = entry.seasons.flatMap { it.episodes }
                    val epIdx = allEpisodes.indexOfFirst { ep ->
                        ep.video.mediaKey == matchedVideo.mediaKey || ep.video.uri == matchedVideo.uri
                    }
                    if (epIdx >= 0) {
                        val items = allEpisodes.map { ep ->
                            PlaylistItem(
                                mediaKey = ep.video.mediaKey,
                                uri = ep.video.uri,
                                title = ep.metadata?.playerDisplayTitle ?: ep.video.title,
                                displayName = ep.video.displayName,
                                filePath = ep.video.filePath,
                                folderName = entry.title,
                                durationMs = ep.video.durationMs,
                            )
                        }
                        return ResolvedFolderPlaylist(
                            folderName = entry.title,
                            items = items,
                            currentIndex = epIdx,
                            isSeries = true,
                        )
                    }
                }
            }

            // Movie / non-series: keep single-item playlist so movies never auto-play next movie
            val single = PlaylistItem(
                mediaKey = matchedVideo.mediaKey,
                uri = matchedVideo.uri,
                title = metadataMap[matchedVideo.mediaKey]?.playerDisplayTitle ?: matchedVideo.title,
                displayName = matchedVideo.displayName,
                filePath = matchedVideo.filePath,
                folderName = matchedVideo.folderName,
                durationMs = matchedVideo.durationMs,
            )
            return ResolvedFolderPlaylist(
                folderName = matchedVideo.folderName,
                items = listOf(single),
                currentIndex = 0,
                isSeries = false,
            )
        }
    }
}
