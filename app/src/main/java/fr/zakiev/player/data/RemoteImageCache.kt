package fr.zakiev.player.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import fr.zakiev.player.util.NetBounds
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection

/**
 * Hardened two-level (memory LRU + bounded disk LRU) image cache strictly locked to TMDB images:
 * - Only allows https://image.tmdb.org/t/p/... (blocks SSRF from untrusted LAN servers)
 * - Disables redirects and enforces a 5 MiB download cap
 * - Two-pass BitmapFactory decoding with max dimension check (blocks OOM image bombs)
 * - In-flight deduplication + bounded concurrency + atomic disk writes + periodic LRU eviction (40 MiB cap)
 */
class RemoteImageCache(context: Context) {

    private val diskDir = File(context.cacheDir, "tmdb_images").apply { mkdirs() }
    private val memoryCache: LruCache<String, Bitmap>
    private val diskLock = Any()
    private val fetchSemaphore = Semaphore(5)
    private val loadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> })
    private val inFlight = ConcurrentHashMap<String, Deferred<Bitmap?>>()
    private val writesSincePrune = AtomicInteger(0)
    private val tmpFileSeq = AtomicInteger(0)

    init {
        val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val cacheSizeKb = (maxMemoryKb / 8).coerceIn(4 * 1024, 24 * 1024)
        memoryCache = object : LruCache<String, Bitmap>(cacheSizeKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    fun getCached(url: String): Bitmap? {
        if (!NetBounds.isAllowedTmdbImageUrl(url)) return null
        return memoryCache.get(url)
    }

    fun trimMemory(evictAll: Boolean) {
        if (evictAll) {
            memoryCache.evictAll()
        } else {
            memoryCache.trimToSize(memoryCache.maxSize() / 2)
        }
    }

    suspend fun load(url: String): Bitmap? {
        if (!NetBounds.isAllowedTmdbImageUrl(url)) return null
        memoryCache.get(url)?.let { return it }

        val deferred = inFlight.computeIfAbsent(url) {
            loadScope.async {
                try {
                    memoryCache.get(url)?.let { return@async it }

                    val hashKey = NetBounds.sha256Hex(url.toByteArray(Charsets.UTF_8)).take(32)
                    val diskFile = File(diskDir, "$hashKey.img")
                    if (diskFile.exists() && diskFile.length() in 1..MAX_IMAGE_BYTES) {
                        val decoded = decodeBoundedFile(diskFile)
                        if (decoded != null) {
                            runCatching { diskFile.setLastModified(System.currentTimeMillis()) }
                            memoryCache.put(url, decoded)
                            return@async decoded
                        }
                    }

                    fetchSemaphore.withPermit {
                        memoryCache.get(url)?.let { return@withPermit it }
                        val bytes = downloadBytes(url) ?: return@withPermit null
                        val decoded = decodeBoundedBytes(bytes) ?: return@withPermit null
                        synchronized(diskLock) {
                            runCatching {
                                val tmp = File(diskDir, "$hashKey.${tmpFileSeq.incrementAndGet()}.tmp")
                                tmp.writeBytes(bytes)
                                if (!tmp.renameTo(diskFile)) {
                                    tmp.copyTo(diskFile, overwrite = true)
                                    tmp.delete()
                                }
                                if (writesSincePrune.incrementAndGet() >= 12) {
                                    writesSincePrune.set(0)
                                    pruneDiskCacheLocked()
                                }
                            }
                        }
                        memoryCache.put(url, decoded)
                        decoded
                    }
                } finally {
                    inFlight.remove(url)
                }
            }
        }
        return deferred.await()
    }

    fun clear() {
        memoryCache.evictAll()
        synchronized(diskLock) {
            runCatching { diskDir.listFiles()?.forEach { it.delete() } }
        }
    }

    private fun downloadBytes(url: String): ByteArray? = runCatching {
        if (!NetBounds.isAllowedTmdbImageUrl(url)) return@runCatching null
        val conn = (URL(url).openConnection() as HttpsURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            instanceFollowRedirects = false
        }
        try {
            if (conn.responseCode in 200..299) {
                if (conn.contentLengthLong > MAX_IMAGE_BYTES) return@runCatching null
                conn.inputStream.use { NetBounds.readBytesBounded(it, MAX_IMAGE_BYTES) }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun decodeBoundedFile(file: File): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val sampleSize = computeSafeSampleSize(bounds.outWidth, bounds.outHeight) ?: return@runCatching null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()

    private fun decodeBoundedBytes(bytes: ByteArray): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val sampleSize = computeSafeSampleSize(bounds.outWidth, bounds.outHeight) ?: return@runCatching null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()

    private fun computeSafeSampleSize(width: Int, height: Int): Int? {
        if (width <= 0 || height <= 0) return null
        if (width > MAX_ALLOWED_DIMENSION_PX || height > MAX_ALLOWED_DIMENSION_PX) return null
        var sample = 1
        while (width / sample > TARGET_MAX_DIMENSION_PX || height / sample > TARGET_MAX_DIMENSION_PX) {
            sample *= 2
        }
        return sample
    }

    private fun pruneDiskCacheLocked() {
        val files = diskDir.listFiles()?.filter { it.isFile } ?: return
        var totalBytes = files.sumOf { it.length() }
        if (totalBytes <= MAX_DISK_CACHE_BYTES) return
        val sortedOldestFirst = files.sortedBy { it.lastModified() }
        for (file in sortedOldestFirst) {
            if (totalBytes <= DISK_CACHE_EVICT_TARGET_BYTES) break
            val len = file.length()
            if (file.delete()) {
                totalBytes -= len
            }
        }
    }

    companion object {
        private const val MAX_IMAGE_BYTES = 5L * 1024L * 1024L
        private const val MAX_ALLOWED_DIMENSION_PX = 4096
        private const val TARGET_MAX_DIMENSION_PX = 1024
        private const val MAX_DISK_CACHE_BYTES = 40L * 1024L * 1024L
        private const val DISK_CACHE_EVICT_TARGET_BYTES = 30L * 1024L * 1024L
    }
}
