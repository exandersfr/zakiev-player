package fr.zakiev.player.data

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class VideoThumbnailCache(private val context: Context) {

    private val cache: LruCache<String, Bitmap>

    init {
        val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val cacheSizeKb = (maxMemoryKb / 8).coerceIn(4 * 1024, 32 * 1024)
        cache = object : LruCache<String, Bitmap>(cacheSizeKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    fun getCached(key: String): Bitmap? = cache.get(key)

    suspend fun load(
        key: String,
        uri: Uri,
        filePath: String? = null,
        durationMs: Long = 0L,
    ): Bitmap? {
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            cache.get(key)?.let { return@withContext it }
            val bitmap = decodeThumbnail(uri, filePath, durationMs)
            if (bitmap != null) {
                cache.put(key, bitmap)
            }
            bitmap
        }
    }

    private fun decodeThumbnail(uri: Uri, filePath: String?, durationMs: Long): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            val loaded = runCatching {
                context.contentResolver.loadThumbnail(uri, Size(480, 270), null)
            }.getOrNull()
            if (loaded != null) return loaded
        }

        val retriever = MediaMetadataRetriever()
        return try {
            if (!filePath.isNullOrBlank() && File(filePath).canRead()) {
                retriever.setDataSource(filePath)
            } else {
                retriever.setDataSource(context, uri)
            }
            val targetTimeUs = when {
                durationMs > 20_000L -> (durationMs * 150L).coerceAtMost(30_000_000L) // ~15% up to 30s
                durationMs > 4_000L -> 2_000_000L
                else -> 0L
            }
            val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    targetTimeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    480,
                    270,
                )
            } else {
                retriever.getFrameAtTime(targetTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            raw
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
