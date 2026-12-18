package fr.zakiev.player.data

import android.content.Context
import fr.zakiev.player.BuildConfig
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.util.MediaTitleParser
import fr.zakiev.player.util.NetBounds
import fr.zakiev.player.util.ParsedMediaQuery
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection

/**
 * Pure-Kotlin disk serializer for cached TMDB metadata (offline-ready, zero external deps).
 */
object MetadataCacheCodec {
    private const val HEADER = "ZAKIEV_META_V1"

    fun encode(items: Collection<MediaMetadata>): String {
        val sb = StringBuilder()
        sb.append(HEADER).append('\n')
        items.sortedByDescending { it.fetchedAt }.take(500).forEach { m ->
            sb.append(esc(m.mediaKey)).append('\t')
                .append(m.tmdbId).append('\t')
                .append(if (m.isEpisode) "1" else "0").append('\t')
                .append(esc(m.title)).append('\t')
                .append(esc(m.originalTitle.orEmpty())).append('\t')
                .append(esc(m.episodeTitle.orEmpty())).append('\t')
                .append(m.seasonNumber?.toString().orEmpty()).append('\t')
                .append(m.episodeNumber?.toString().orEmpty()).append('\t')
                .append(esc(m.year.orEmpty())).append('\t')
                .append(m.rating?.toString().orEmpty()).append('\t')
                .append(m.runtimeMinutes?.toString().orEmpty()).append('\t')
                .append(esc(m.genres.joinToString("|"))).append('\t')
                .append(esc(m.overview)).append('\t')
                .append(esc(m.director.orEmpty())).append('\t')
                .append(esc(m.cast.joinToString("|"))).append('\t')
                .append(esc(m.posterUrl.orEmpty())).append('\t')
                .append(esc(m.backdropUrl.orEmpty())).append('\t')
                .append(esc(m.stillUrl.orEmpty())).append('\t')
                .append(m.fetchedAt)
                .append('\n')
        }
        return sb.toString()
    }

    fun decode(raw: String): Map<String, MediaMetadata> {
        val lines = raw.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isEmpty() || lines.first().trim() != HEADER) return emptyMap()
        val map = LinkedHashMap<String, MediaMetadata>()
        for (i in 1 until lines.size) {
            val p = lines[i].split('\t')
            if (p.size < 19) continue
            val key = unesc(p[0])
            if (key.isBlank()) continue
            map[key] = MediaMetadata(
                mediaKey = key,
                tmdbId = p[1].toIntOrNull() ?: 0,
                isEpisode = p[2] == "1",
                title = unesc(p[3]),
                originalTitle = unesc(p[4]).takeIf { it.isNotBlank() },
                episodeTitle = unesc(p[5]).takeIf { it.isNotBlank() },
                seasonNumber = p[6].toIntOrNull(),
                episodeNumber = p[7].toIntOrNull(),
                year = unesc(p[8]).takeIf { it.isNotBlank() },
                rating = p[9].toDoubleOrNull(),
                runtimeMinutes = p[10].toIntOrNull(),
                genres = unesc(p[11]).split('|').filter { it.isNotBlank() },
                overview = unesc(p[12]),
                director = unesc(p[13]).takeIf { it.isNotBlank() },
                cast = unesc(p[14]).split('|').filter { it.isNotBlank() },
                posterUrl = unesc(p[15]).takeIf { NetBounds.isAllowedTmdbImageUrl(it) },
                backdropUrl = unesc(p[16]).takeIf { NetBounds.isAllowedTmdbImageUrl(it) },
                stillUrl = unesc(p[17]).takeIf { NetBounds.isAllowedTmdbImageUrl(it) },
                fetchedAt = p[18].toLongOrNull() ?: 0L,
            )
        }
        return map
    }

    private fun esc(s: String): String =
        s.replace("\\", "\\\\")
            .replace("\t", "\\t")
            .replace("\n", "\\n")
            .replace("\r", "\\r")

    private fun unesc(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    't' -> sb.append('\t')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    '\\' -> sb.append('\\')
                    else -> sb.append(s[i + 1])
                }
                i += 2
            } else {
                sb.append(ch)
                i += 1
            }
        }
        return sb.toString()
    }
}

class TmdbMetadataRepository(
    context: Context,
    private val cacheFile: File,
) {
    private val secretPrefs = SecurePrefs(context, PREFS_NAME)
    private val ioExceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + ioExceptionHandler)
    private val networkSemaphore = Semaphore(4)
    private val persistLock = Any()

    private val _metadataMap = MutableStateFlow<Map<String, MediaMetadata>>(loadCache())
    val metadataMap: StateFlow<Map<String, MediaMetadata>> = _metadataMap.asStateFlow()

    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()
    private val negativeKeys = ConcurrentHashMap.newKeySet<String>()

    // Bounded in-memory batch caches so an entire TV season resolves in just 2 requests
    private val showSummaryCache = ConcurrentHashMap<String, CachedShowInfo>()
    private val seasonDetailsCache = ConcurrentHashMap<String, Map<Int, CachedEpisodeInfo>>()

    private data class CachedShowInfo(
        val id: Int,
        val name: String,
        val originalName: String?,
        val year: String?,
        val rating: Double?,
        val genres: List<String>,
        val overview: String,
        val cast: List<String>,
        val posterUrl: String?,
        val backdropUrl: String?,
    )

    private data class CachedEpisodeInfo(
        val name: String?,
        val overview: String?,
        val rating: Double?,
        val runtime: Int?,
        val stillUrl: String?,
    )

    /** Returns only a custom user-supplied TMDB key (never exposes the built-in compile-time key to the UI). */
    fun getUserCustomApiKey(): String = secretPrefs.getString(KEY_TMDB_API).trim()

    fun hasBuiltInApiKey(): Boolean = BuildConfig.TMDB_API_KEY.isNotBlank()

    private fun getEffectiveApiKey(): String {
        val custom = getUserCustomApiKey()
        return if (custom.isNotBlank()) custom else BuildConfig.TMDB_API_KEY
    }

    fun setUserCustomApiKey(newKey: String) {
        secretPrefs.putString(KEY_TMDB_API, newKey.trim())
        negativeKeys.clear()
    }

    fun getCached(mediaKey: String): MediaMetadata? = _metadataMap.value[mediaKey]

    fun putExternalMetadata(items: List<MediaMetadata>) {
        if (items.isEmpty()) return
        synchronized(persistLock) {
            val updated = LinkedHashMap(_metadataMap.value)
            items.forEach { item ->
                if (item.mediaKey.isNotBlank()) {
                    updated[item.mediaKey] = item.copy(
                        posterUrl = item.posterUrl?.takeIf { NetBounds.isAllowedTmdbImageUrl(it) },
                        backdropUrl = item.backdropUrl?.takeIf { NetBounds.isAllowedTmdbImageUrl(it) },
                        stillUrl = item.stillUrl?.takeIf { NetBounds.isAllowedTmdbImageUrl(it) },
                    )
                }
            }
            if (updated.size > MAX_MEMORY_METADATA_ENTRIES) {
                val keysToDrop = updated.entries
                    .sortedBy { it.value.fetchedAt }
                    .take(updated.size - MAX_MEMORY_METADATA_ENTRIES)
                    .map { it.key }
                keysToDrop.forEach { updated.remove(it) }
            }
            _metadataMap.value = updated
        }
    }

    fun clearCache() {
        synchronized(persistLock) {
            _metadataMap.value = emptyMap()
            negativeKeys.clear()
            showSummaryCache.clear()
            seasonDetailsCache.clear()
            runCatching { cacheFile.delete() }
        }
    }

    fun prefetchAsync(
        mediaKey: String,
        fileNameOrTitle: String,
        folderName: String? = null,
        forceRefresh: Boolean = false,
    ) {
        if (mediaKey.isBlank()) return
        if (!forceRefresh && (_metadataMap.value.containsKey(mediaKey) || negativeKeys.contains(mediaKey))) {
            return
        }
        if (!inFlightKeys.add(mediaKey)) return

        ioScope.launch {
            try {
                fetchForMedia(mediaKey, fileNameOrTitle, folderName, forceRefresh)
            } catch (_: Throwable) {
                // Never crash UI on metadata fetch failures
            } finally {
                inFlightKeys.remove(mediaKey)
            }
        }
    }

    suspend fun fetchForMedia(
        mediaKey: String,
        fileNameOrTitle: String,
        folderName: String? = null,
        forceRefresh: Boolean = false,
    ): MediaMetadata? = withContext(Dispatchers.IO) {
        try {
            if (mediaKey.isBlank()) return@withContext null
            if (!forceRefresh) {
                _metadataMap.value[mediaKey]?.let { return@withContext it }
                if (negativeKeys.contains(mediaKey)) return@withContext null
            }

            val apiKey = getEffectiveApiKey()
            if (apiKey.isBlank()) return@withContext null
            val encodedKey = URLEncoder.encode(apiKey, "UTF-8")

            val parsed = MediaTitleParser.parse(fileNameOrTitle, folderName)
            if (parsed.cleanTitle.length < 2) {
                negativeKeys.add(mediaKey)
                return@withContext null
            }

            networkSemaphore.withPermit {
                val result = if (parsed.isEpisode) {
                    fetchEpisodeMetadata(encodedKey, mediaKey, parsed)
                        ?: fetchMovieMetadata(encodedKey, mediaKey, parsed)
                } else {
                    fetchMovieMetadata(encodedKey, mediaKey, parsed)
                        ?: fetchShowFallbackMetadata(encodedKey, mediaKey, parsed)
                }

                if (result != null) {
                    saveToCache(result)
                    result
                } else {
                    negativeKeys.add(mediaKey)
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun fetchMovieMetadata(
        encodedKey: String,
        mediaKey: String,
        query: ParsedMediaQuery,
    ): MediaMetadata? {
        val encodedQuery = URLEncoder.encode(query.cleanTitle, "UTF-8")
        val yearParam = query.year?.let { "&year=$it" }.orEmpty()
        var searchJson = httpGetJson(
            "$API_BASE/search/movie?api_key=$encodedKey&language=fr-FR&query=$encodedQuery$yearParam"
        )
        var results = searchJson?.optJSONArray("results")

        if ((results == null || results.length() == 0) && query.year != null) {
            searchJson = httpGetJson(
                "$API_BASE/search/movie?api_key=$encodedKey&language=fr-FR&query=$encodedQuery"
            )
            results = searchJson?.optJSONArray("results")
        }

        if (results == null || results.length() == 0) return null
        val best = results.optJSONObject(0) ?: return null
        val movieId = best.optInt("id", 0)
        if (movieId <= 0) return null

        val detail = httpGetJson(
            "$API_BASE/movie/$movieId?api_key=$encodedKey&language=fr-FR&append_to_response=credits"
        ) ?: best

        var overview = detail.optString("overview").trim()
        if (overview.isBlank()) {
            val enDetail = httpGetJson("$API_BASE/movie/$movieId?api_key=$encodedKey&language=en-US")
            overview = enDetail?.optString("overview")?.trim().orEmpty()
        }

        val genres = parseGenres(detail.optJSONArray("genres"))
        val credits = detail.optJSONObject("credits")
        val director = findDirector(credits?.optJSONArray("crew"))
        val cast = parseTopCast(credits?.optJSONArray("cast"))
        val releaseDate = detail.optString("release_date").takeIf { it.length >= 4 }?.substring(0, 4)

        return MediaMetadata(
            mediaKey = mediaKey,
            tmdbId = movieId,
            isEpisode = false,
            title = detail.optString("title").ifBlank { best.optString("title", query.cleanTitle) },
            originalTitle = detail.optString("original_title").takeIf { it.isNotBlank() },
            year = releaseDate ?: query.year?.toString(),
            rating = detail.optDouble("vote_average", 0.0).takeIf { !it.isNaN() && it > 0.0 },
            runtimeMinutes = detail.optInt("runtime", 0).takeIf { it > 0 },
            genres = genres,
            overview = overview,
            director = director,
            cast = cast,
            posterUrl = imageUrl(detail.optString("poster_path"), "w500"),
            backdropUrl = imageUrl(detail.optString("backdrop_path"), "w780"),
        )
    }

    private fun fetchEpisodeMetadata(
        encodedKey: String,
        mediaKey: String,
        query: ParsedMediaQuery,
    ): MediaMetadata? {
        val season = query.season ?: return null
        val episode = query.episode ?: return null
        val show = getOrFetchShow(encodedKey, query) ?: return null
        val seasonEpisodes = getOrFetchSeason(encodedKey, show.id, season)
        val ep = seasonEpisodes[episode]

        return MediaMetadata(
            mediaKey = mediaKey,
            tmdbId = show.id,
            isEpisode = true,
            title = show.name,
            originalTitle = show.originalName,
            episodeTitle = ep?.name?.takeIf { it.isNotBlank() },
            seasonNumber = season,
            episodeNumber = episode,
            year = show.year,
            rating = ep?.rating ?: show.rating,
            runtimeMinutes = ep?.runtime,
            genres = show.genres,
            overview = ep?.overview?.takeIf { it.isNotBlank() } ?: show.overview,
            director = null,
            cast = show.cast,
            posterUrl = show.posterUrl,
            backdropUrl = show.backdropUrl,
            stillUrl = ep?.stillUrl,
        )
    }

    private fun fetchShowFallbackMetadata(
        encodedKey: String,
        mediaKey: String,
        query: ParsedMediaQuery,
    ): MediaMetadata? {
        val show = getOrFetchShow(encodedKey, query) ?: return null
        return MediaMetadata(
            mediaKey = mediaKey,
            tmdbId = show.id,
            isEpisode = false,
            title = show.name,
            originalTitle = show.originalName,
            year = show.year,
            rating = show.rating,
            genres = show.genres,
            overview = show.overview,
            cast = show.cast,
            posterUrl = show.posterUrl,
            backdropUrl = show.backdropUrl,
        )
    }

    private fun getOrFetchShow(encodedKey: String, query: ParsedMediaQuery): CachedShowInfo? {
        val cacheKey = "${query.cleanTitle.lowercase()}|${query.year ?: ""}"
        showSummaryCache[cacheKey]?.let { return it }

        val encoded = URLEncoder.encode(query.cleanTitle, "UTF-8")
        val yearParam = query.year?.let { "&first_air_date_year=$it" }.orEmpty()
        var searchJson = httpGetJson(
            "$API_BASE/search/tv?api_key=$encodedKey&language=fr-FR&query=$encoded$yearParam"
        )
        var results = searchJson?.optJSONArray("results")
        if ((results == null || results.length() == 0) && query.year != null) {
            searchJson = httpGetJson(
                "$API_BASE/search/tv?api_key=$encodedKey&language=fr-FR&query=$encoded"
            )
            results = searchJson?.optJSONArray("results")
        }
        if (results == null || results.length() == 0) return null
        val best = results.optJSONObject(0) ?: return null
        val tvId = best.optInt("id", 0)
        if (tvId <= 0) return null

        val detail = httpGetJson(
            "$API_BASE/tv/$tvId?api_key=$encodedKey&language=fr-FR&append_to_response=credits"
        ) ?: best

        val info = CachedShowInfo(
            id = tvId,
            name = detail.optString("name").ifBlank { best.optString("name", query.cleanTitle) },
            originalName = detail.optString("original_name").takeIf { it.isNotBlank() },
            year = detail.optString("first_air_date").takeIf { it.length >= 4 }?.substring(0, 4),
            rating = detail.optDouble("vote_average", 0.0).takeIf { !it.isNaN() && it > 0.0 },
            genres = parseGenres(detail.optJSONArray("genres")),
            overview = detail.optString("overview").trim(),
            cast = parseTopCast(detail.optJSONObject("credits")?.optJSONArray("cast")),
            posterUrl = imageUrl(detail.optString("poster_path"), "w500"),
            backdropUrl = imageUrl(detail.optString("backdrop_path"), "w780"),
        )
        if (showSummaryCache.size >= MAX_SHOW_CACHE_ENTRIES) {
            showSummaryCache.clear()
        }
        showSummaryCache[cacheKey] = info
        return info
    }

    private fun getOrFetchSeason(encodedKey: String, tvId: Int, season: Int): Map<Int, CachedEpisodeInfo> {
        val seasonKey = "$tvId:$season"
        seasonDetailsCache[seasonKey]?.let { return it }

        val json = httpGetJson("$API_BASE/tv/$tvId/season/$season?api_key=$encodedKey&language=fr-FR")
        val episodes = json?.optJSONArray("episodes") ?: return emptyMap()
        val parsed = HashMap<Int, CachedEpisodeInfo>(episodes.length())
        for (i in 0 until episodes.length()) {
            val ep = episodes.optJSONObject(i) ?: continue
            val epNum = ep.optInt("episode_number", -1)
            if (epNum < 0) continue
            parsed[epNum] = CachedEpisodeInfo(
                name = ep.optString("name").takeIf { it.isNotBlank() },
                overview = ep.optString("overview").trim().takeIf { it.isNotBlank() },
                rating = ep.optDouble("vote_average", 0.0).takeIf { !it.isNaN() && it > 0.0 },
                runtime = ep.optInt("runtime", 0).takeIf { it > 0 },
                stillUrl = imageUrl(ep.optString("still_path"), "w500"),
            )
        }
        if (seasonDetailsCache.size >= MAX_SEASON_CACHE_ENTRIES) {
            seasonDetailsCache.clear()
        }
        seasonDetailsCache[seasonKey] = parsed
        return parsed
    }

    private fun parseGenres(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val name = arr.optJSONObject(i)?.optString("name")?.trim()
                if (!name.isNullOrBlank()) add(name)
            }
        }.take(4)
    }

    private fun findDirector(crew: JSONArray?): String? {
        if (crew == null) return null
        for (i in 0 until crew.length()) {
            val person = crew.optJSONObject(i) ?: continue
            if (person.optString("job").equals("Director", ignoreCase = true)) {
                val name = person.optString("name").trim()
                if (name.isNotBlank()) return name
            }
        }
        return null
    }

    private fun parseTopCast(cast: JSONArray?): List<String> {
        if (cast == null) return emptyList()
        return buildList {
            for (i in 0 until cast.length().coerceAtMost(6)) {
                val name = cast.optJSONObject(i)?.optString("name")?.trim()
                if (!name.isNullOrBlank()) add(name)
            }
        }
    }

    private fun imageUrl(path: String?, size: String): String? {
        val clean = path?.trim()
        if (!NetBounds.isAllowedTmdbImagePath(clean)) return null
        val url = "https://image.tmdb.org/t/p/$size$clean"
        return url.takeIf { NetBounds.isAllowedTmdbImageUrl(it) }
    }

    private fun httpGetJson(url: String): JSONObject? = runCatching {
        val conn = (URL(url).openConnection() as HttpsURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.use { NetBounds.readTextBounded(it, MAX_TMDB_JSON_BYTES) }
                JSONObject(body)
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun saveToCache(item: MediaMetadata) {
        synchronized(persistLock) {
            val updated = LinkedHashMap(_metadataMap.value)
            updated[item.mediaKey] = item
            if (updated.size > MAX_MEMORY_METADATA_ENTRIES) {
                val keysToDrop = updated.entries
                    .sortedBy { it.value.fetchedAt }
                    .take(updated.size - MAX_MEMORY_METADATA_ENTRIES)
                    .map { it.key }
                keysToDrop.forEach { updated.remove(it) }
            }
            _metadataMap.value = updated
            runCatching {
                cacheFile.parentFile?.mkdirs()
                val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
                tmp.writeText(MetadataCacheCodec.encode(updated.values), Charsets.UTF_8)
                if (!tmp.renameTo(cacheFile)) {
                    tmp.copyTo(cacheFile, overwrite = true)
                    tmp.delete()
                }
            }
        }
    }

    private fun loadCache(): Map<String, MediaMetadata> {
        if (!cacheFile.exists()) return emptyMap()
        return runCatching {
            MetadataCacheCodec.decode(cacheFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyMap())
    }

    companion object {
        private const val API_BASE = "https://api.themoviedb.org/3"
        private const val PREFS_NAME = "zakiev_tmdb_secret_prefs"
        private const val KEY_TMDB_API = "tmdb_api_key"
        private const val MAX_TMDB_JSON_BYTES = 1L * 1024L * 1024L
        private const val MAX_MEMORY_METADATA_ENTRIES = 1000
        private const val MAX_SHOW_CACHE_ENTRIES = 200
        private const val MAX_SEASON_CACHE_ENTRIES = 200
    }
}
