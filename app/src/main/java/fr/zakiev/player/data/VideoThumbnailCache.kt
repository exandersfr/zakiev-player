package fr.zakiev.player.data

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

class VideoThumbnailCache(private val context: Context) {

    private val cache: LruCache<String, Bitmap>
    private val decodeSemaphore = Semaphore(3)
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()

    init {
        val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val cacheSizeKb = (maxMemoryKb / 8).coerceIn(4 * 1024, 24 * 1024)
        cache = object : LruCache<String, Bitmap>(cacheSizeKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    fun getCached(key: String): Bitmap? = cache.get(key)

    fun trimMemory(evictAll: Boolean) {
        if (evictAll) {
            cache.evictAll()
        } else {
            cache.trimToSize(cache.maxSize() / 2)
        }
    }

    suspend fun load(
        key: String,
        uri: Uri,
        filePath: String? = null,
        durationMs: Long = 0L,
    ): Bitmap? {
        cache.get(key)?.let { return it }
        val newDeferred = CompletableDeferred<Bitmap?>()
        val existing = inFlight.putIfAbsent(key, newDeferred)
        if (existing != null) {
            return existing.await()
        }
        return try {
            val bitmap = withContext(Dispatchers.IO) {
                cache.get(key)?.let { return@withContext it }
                decodeSemaphore.withPermit {
                    cache.get(key)?.let { return@withPermit it }
                    val decoded = decodeThumbnail(uri, filePath, durationMs)
                    if (decoded != null) {
                        cache.put(key, decoded)
                    }
                    decoded
                }
            }
            newDeferred.complete(bitmap)
            bitmap
        } catch (t: Throwable) {
            newDeferred.complete(null)
            throw t
        } finally {
            inFlight.remove(key, newDeferred)
        }
    }

    private fun decodeThumbnail(uri: Uri, filePath: String?, durationMs: Long): Bitmap? {
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme == "http" || scheme == "https") {
            return null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && scheme == "content") {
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
                val frame = retriever.getFrameAtTime(targetTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null && (frame.width > 480 || frame.height > 270)) {
                    val scale = min(480f / frame.width, 270f / frame.height)
                    val dstW = (frame.width * scale).toInt().coerceAtLeast(1)
                    val dstH = (frame.height * scale).toInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(frame, dstW, dstH, true)
                    if (scaled !== frame) frame.recycle()
                    scaled
                } else {
                    frame
                }
            }
            raw
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
