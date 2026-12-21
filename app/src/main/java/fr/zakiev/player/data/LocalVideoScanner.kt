package fr.zakiev.player.data

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import fr.zakiev.player.R
import fr.zakiev.player.model.VideoFolder
import fr.zakiev.player.model.VideoItem
import fr.zakiev.player.util.UriMetaResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class LibraryScanResult(
    val videos: List<VideoItem>,
    val folders: List<VideoFolder>,
)

class LocalVideoScanner(private val context: Context) {

    @Volatile
    private var lastScanResult: LibraryScanResult? = null
    @Volatile
    private var lastScanElapsedMs: Long = 0L

    suspend fun getCachedOrScan(maxAgeMs: Long = 45_000L): LibraryScanResult {
        val cached = lastScanResult
        if (cached != null && SystemClock.elapsedRealtime() - lastScanElapsedMs <= maxAgeMs) {
            return cached
        }
        return scan()
    }

    suspend fun scan(): LibraryScanResult = withContext(Dispatchers.IO) {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        @Suppress("DEPRECATION")
        val projection = mutableListOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.DATA,
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                add(MediaStore.Video.Media.RELATIVE_PATH)
                add(MediaStore.Video.Media.ORIENTATION)
            }
        }.toTypedArray()

        val videos = mutableListOf<VideoItem>()
        val sortOrder = "${MediaStore.Video.Media.DATE_MODIFIED} DESC"

        runCatching {
            context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val titleCol = cursor.getColumnIndex(MediaStore.Video.Media.TITLE)
                val durationCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                val widthCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
                val heightCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)
                val dateCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED)
                val mimeCol = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
                @Suppress("DEPRECATION")
                val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                val bucketCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                } else {
                    -1
                }
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                } else {
                    -1
                }
                val orientationCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.ORIENTATION)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val displayName = cursor.getString(nameCol) ?: continue
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (size <= 0L) continue

                    val filePath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val rawTitle = if (titleCol >= 0) cursor.getString(titleCol) else null
                    val title = UriMetaResolver.stripExtension(displayName)
                        .ifBlank { rawTitle ?: displayName }

                    val bucketName = if (bucketCol >= 0) cursor.getString(bucketCol) else null
                    val relPath = if (relPathCol >= 0) cursor.getString(relPathCol) else null
                    val folderName = when {
                        !bucketName.isNullOrBlank() -> bucketName
                        !filePath.isNullOrBlank() ->
                            File(filePath).parentFile?.name ?: context.getString(R.string.folder_internal_storage)
                        else -> context.getString(R.string.folder_videos)
                    }
                    val folderPath = when {
                        !filePath.isNullOrBlank() -> File(filePath).parent ?: folderName
                        !relPath.isNullOrBlank() -> relPath.trimEnd('/')
                        else -> folderName
                    }

                    val rawWidth = if (widthCol >= 0) cursor.getInt(widthCol) else 0
                    val rawHeight = if (heightCol >= 0) cursor.getInt(heightCol) else 0
                    val rotationDeg = if (orientationCol >= 0) cursor.getInt(orientationCol) else 0
                    val isRotated = rotationDeg == 90 || rotationDeg == 270
                    val displayWidth = if (isRotated) rawHeight else rawWidth
                    val displayHeight = if (isRotated) rawWidth else rawHeight

                    val contentUri = ContentUris.withAppendedId(collection, id)
                    val ext = displayName.substringAfterLast('.', "").uppercase(Locale.ROOT)
                    videos += VideoItem(
                        id = id,
                        uri = contentUri,
                        title = title,
                        displayName = displayName,
                        filePath = filePath,
                        folderName = folderName,
                        folderPath = folderPath,
                        durationMs = if (durationCol >= 0) cursor.getLong(durationCol) else 0L,
                        sizeBytes = size,
                        width = displayWidth,
                        height = displayHeight,
                        dateModifiedSec = if (dateCol >= 0) cursor.getLong(dateCol) else 0L,
                        mimeType = (if (mimeCol >= 0) cursor.getString(mimeCol) else null) ?: "video/*",
                        extension = ext.ifBlank { "VID" },
                    )
                }
            }
        }

        val folders = videos
            .groupBy { it.folderPath }
            .map { (path, group) ->
                val sortedGroup = group.sortedByDescending { it.dateModifiedSec }
                VideoFolder(
                    name = sortedGroup.first().folderName,
                    path = path,
                    videoCount = sortedGroup.size,
                    totalDurationMs = sortedGroup.sumOf { it.durationMs.coerceAtLeast(0L) },
                    previewVideo = sortedGroup.first(),
                )
            }
            .sortedWith(compareByDescending<VideoFolder> { it.videoCount }.thenBy { it.name.lowercase(Locale.ROOT) })

        LibraryScanResult(videos = videos, folders = folders).also {
            lastScanResult = it
            lastScanElapsedMs = SystemClock.elapsedRealtime()
        }
    }
}
