package fr.zakiev.player.data

import android.content.Context
import android.util.LruCache
import fr.zakiev.player.BuildConfig
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.util.AppLanguageManager
import fr.zakiev.player.util.MediaTitleParser
import fr.zakiev.player.util.NetBounds
import fr.zakiev.player.util.ParsedMediaQuery
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
import kotlin.math.abs
import kotlin.math.ln

/**
 * Pure-Kotlin candidate ranker (unit-testable on JVM) so popular modern series/movies
 * (e.g. Doctor Who 2005 vs 1963) beat low-vote classic homonyms unless a year is explicit.
 */
data class TmdbRankCandidate(
    val id: Int,
    val title: String,
    val originalTitle: String = "",
    val year: Int? = null,
    val voteCount: Int = 0,
    val popularity: Double = 0.0,
    val hasPoster: Boolean = false,
    val hasOverview: Boolean = false,
)

object TmdbCandidateRanker {
    fun score(candidate: TmdbRankCandidate, query: ParsedMediaQuery, resultIndex: Int): Double {
        val qNorm = MediaTitleParser.normalizeForMatch(query.cleanTitle)
        val qExp = MediaTitleParser.expandCommonAbbreviations(qNorm)
        val tNorm = MediaTitleParser.normalizeForMatch(candidate.title)
        val tExp = MediaTitleParser.expandCommonAbbreviations(tNorm)
        val oNorm = MediaTitleParser.normalizeForMatch(candidate.originalTitle)
        val oExp = MediaTitleParser.expandCommonAbbreviations(oNorm)

        var score = 0.0
        if (qNorm.isNotEmpty() && (tNorm == qNorm || oNorm == qNorm || tExp == qExp || oExp == qExp)) {
            score += 100.0
        } else if (qExp.isNotEmpty() && (tExp.startsWith(qExp) || oExp.startsWith(qExp))) {
            score += 45.0
        } else if (qExp.isNotEmpty() && (tExp.contains(qExp) || oExp.contains(qExp) || (tExp.length >= 4 && qExp.contains(tExp)))) {
            score += 20.0
        }

        score += (10 - resultIndex).coerceAtLeast(0) * 1.2

        val candYear = candidate.year
        when {
            query.year != null && candYear != null -> {
                score += when {
                    candYear == query.year -> 85.0
                    abs(candYear - query.year) == 1 -> 40.0
                    else -> -25.0
                }
            }
            query.year == null && candYear != null -> {
                score += when {
                    candYear >= 2000 -> 14.0
                    candYear >= 1990 -> 6.0
                    candYear < 1985 -> -12.0
                    else -> 0.0
                }
            }
        }

        score += ln(candidate.voteCount.coerceAtLeast(0).toDouble() + 1.0) * 12.0
        score += ln(candidate.popularity.coerceAtLeast(0.0) + 1.0) * 3.0
        if (candidate.hasPoster) score += 5.0
        if (candidate.hasOverview) score += 3.0
        return score
    }

    fun rank(candidates: List<TmdbRankCandidate>, query: ParsedMediaQuery): List<Pair<TmdbRankCandidate, Double>> {
        val seen = HashSet<Int>()
        return candidates.mapIndexedNotNull { idx, cand ->
            if (cand.id <= 0 || !seen.add(cand.id)) null
            else cand to score(cand, query, idx)
        }.sortedByDescending { it.second }
    }
}

/**
 * Pure-Kotlin disk serializer for cached TMDB metadata (offline-ready, zero external deps).
 */
object MetadataCacheCodec {
    private const val HEADER = "ZAKIEV_META_V1"

    fun encode(items: Collection<MediaMetadata>): String {
        val sb = StringBuilder()
        sb.append(HEADER).append('\n')
        items.sortedByDescending { it.fetchedAt }.take(1000).forEach { m ->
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
                .append(esc(encodePipeList(m.genres))).append('\t')
                .append(esc(m.overview)).append('\t')
                .append(esc(m.director.orEmpty())).append('\t')
                .append(esc(encodePipeList(m.cast))).append('\t')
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
                genres = decodePipeList(unesc(p[11])),
                overview = unesc(p[12]),
                director = unesc(p[13]).takeIf { it.isNotBlank() },
                cast = decodePipeList(unesc(p[14])),
                posterUrl = unesc(p[15]).takeIf { NetBounds.isAllowedTmdbImageUrl(it) },
                backdropUrl = unesc(p[16]).takeIf { NetBounds.isAllowedTmdbImageUrl(it) },
                stillUrl = unesc(p[17]).takeIf { NetBounds.isAllowedTmdbImageUrl(it) },
                fetchedAt = p[18].toLongOrNull() ?: 0L,
            )
        }
        return map
    }

    private fun encodePipeList(values: List<String>): String =
        values.filter { it.isNotBlank() }.joinToString("|") { v ->
            v.replace("\\", "\\\\").replace("|", "\\|")
        }

    private fun decodePipeList(raw: String): List<String> {
        if (raw.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length && (raw[i + 1] == '|' || raw[i + 1] == '\\')) {
                cur.append(raw[i + 1])
                i += 2
            } else if (ch == '|') {
                val item = cur.toString()
                if (item.isNotBlank()) out.add(item)
                cur.clear()
                i += 1
            } else {
                cur.append(ch)
                i += 1
            }
        }
        val last = cur.toString()
        if (last.isNotBlank()) out.add(last)
        return out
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
    private val appContext = context.applicationContext
    private val secretPrefs = SecurePrefs(context, PREFS_NAME)
    private val ioExceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + ioExceptionHandler)
    private val networkSemaphore = Semaphore(4)
    private val persistLock = Any()
    private val transientCacheLock = Any()

    // Separate local persisted metadata from transient remote bridge metadata
    // so remote items never evict or overwrite local TMDB cache on disk.
    private val localMetadata = LinkedHashMap<String, MediaMetadata>()
    private val externalMetadata = LinkedHashMap<String, MediaMetadata>()
    private val _metadataMap = MutableStateFlow<Map<String, MediaMetadata>>(emptyMap())
    val metadataMap: StateFlow<Map<String, MediaMetadata>> = _metadataMap.asStateFlow()

    @Volatile
    private var uiPublishJob: Job? = null
    @Volatile
    private var diskPersistJob: Job? = null

    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()
    private val negativeKeys = LruCache<String, Boolean>(MAX_NEGATIVE_CACHE_ENTRIES)

    // Bounded LRU in-memory batch caches keyed with language so an entire TV season resolves in just 2 requests
    private val showSummaryCache = LruCache<String, CachedShowInfo>(MAX_SHOW_CACHE_ENTRIES)
    private val showByIdCache = LruCache<String, CachedShowInfo>(MAX_SHOW_CACHE_ENTRIES)
    private val seasonDetailsCache = LruCache<String, Map<Int, CachedEpisodeInfo>>(MAX_SEASON_CACHE_ENTRIES)

    init {
        ioScope.launch {
            val loaded = loadCache()
            if (loaded.isNotEmpty()) {
                synchronized(persistLock) {
                    loaded.forEach { (k, v) -> localMetadata.putIfAbsent(k, v) }
                    publishMergedMapLocked()
                }
            }
        }
    }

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
        val availableSeasons: Set<Int>,
        val numberOfSeasons: Int,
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
        synchronized(transientCacheLock) { negativeKeys.evictAll() }
    }

    fun getCached(mediaKey: String): MediaMetadata? {
        _metadataMap.value[mediaKey]?.let { return it }
        return synchronized(persistLock) {
            localMetadata[mediaKey] ?: externalMetadata[mediaKey]
        }
    }

    fun putExternalMetadata(items: List<MediaMetadata>) {
        if (items.isEmpty()) return
        synchronized(persistLock) {
            var changed = false
            items.forEach { item ->
                if (item.mediaKey.isNotBlank()) {
                    val sanitized = item.copy(
                        posterUrl = item.posterUrl?.takeIf { NetBounds.isAllowedTmdbImageUrl(it) },
                        backdropUrl = item.backdropUrl?.takeIf { NetBounds.isAllowedTmdbImageUrl(it) },
                        stillUrl = item.stillUrl?.takeIf { NetBounds.isAllowedTmdbImageUrl(it) },
                    )
                    if (externalMetadata[item.mediaKey] != sanitized) {
                        externalMetadata[item.mediaKey] = sanitized
                        changed = true
                    }
                }
            }
            if (externalMetadata.size > MAX_MEMORY_METADATA_ENTRIES) {
                val keysToDrop = externalMetadata.keys
                    .take(externalMetadata.size - MAX_MEMORY_METADATA_ENTRIES)
                keysToDrop.forEach { externalMetadata.remove(it) }
                changed = true
            }
            if (changed) {
                publishMergedMapLocked()
            }
        }
    }

    fun clearExternalMetadata() {
        synchronized(persistLock) {
            if (externalMetadata.isNotEmpty()) {
                externalMetadata.clear()
                publishMergedMapLocked()
            }
        }
    }

    fun trimTransientCaches() {
        synchronized(transientCacheLock) {
            showSummaryCache.evictAll()
            showByIdCache.evictAll()
            seasonDetailsCache.evictAll()
        }
    }

    fun clearCache() {
        uiPublishJob?.cancel()
        diskPersistJob?.cancel()
        synchronized(persistLock) {
            localMetadata.clear()
            externalMetadata.clear()
            _metadataMap.value = emptyMap()
            runCatching { cacheFile.delete() }
        }
        synchronized(transientCacheLock) {
            negativeKeys.evictAll()
            showSummaryCache.evictAll()
            showByIdCache.evictAll()
            seasonDetailsCache.evictAll()
        }
    }

    private fun isNegativeCached(mediaKey: String): Boolean =
        synchronized(transientCacheLock) { negativeKeys.get(mediaKey) == true }

    private fun markNegativeCached(mediaKey: String) {
        synchronized(transientCacheLock) { negativeKeys.put(mediaKey, true) }
    }

    fun prefetchAsync(
        mediaKey: String,
        fileNameOrTitle: String,
        folderName: String? = null,
        forceRefresh: Boolean = false,
        parentFolderName: String? = null,
    ) {
        if (mediaKey.isBlank()) return
        if (!forceRefresh && (getCached(mediaKey) != null || isNegativeCached(mediaKey))) {
            return
        }
        if (!inFlightKeys.add(mediaKey)) return

        ioScope.launch {
            try {
                fetchForMedia(mediaKey, fileNameOrTitle, folderName, forceRefresh, parentFolderName)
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
        parentFolderName: String? = null,
    ): MediaMetadata? = withContext(Dispatchers.IO) {
        try {
            if (mediaKey.isBlank()) return@withContext null
            if (!forceRefresh) {
                getCached(mediaKey)?.let { return@withContext it }
                if (isNegativeCached(mediaKey)) return@withContext null
            }

            val apiKey = getEffectiveApiKey()
            if (apiKey.isBlank()) return@withContext null
            val encodedKey = URLEncoder.encode(apiKey, "UTF-8")

            val parsed = MediaTitleParser.parse(fileNameOrTitle, folderName, parentFolderName)
            val minLen = if (parsed.year != null || parsed.isEpisode) 1 else 2
            if (parsed.cleanTitle.length < minLen) {
                markNegativeCached(mediaKey)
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
                    saveToCache(result, immediatePublish = forceRefresh)
                    result
                } else {
                    markNegativeCached(mediaKey)
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractRankCandidates(arr: JSONArray?, isTv: Boolean): List<TmdbRankCandidate> {
        if (arr == null) return emptyList()
        val titleField = if (isTv) "name" else "title"
        val origField = if (isTv) "original_name" else "original_title"
        val dateField = if (isTv) "first_air_date" else "release_date"
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optInt("id", 0)
                if (id <= 0) continue
                val dateStr = obj.optString(dateField)
                val year = dateStr.takeIf { it.length >= 4 }?.substring(0, 4)?.toIntOrNull()
                add(
                    TmdbRankCandidate(
                        id = id,
                        title = obj.optString(titleField),
                        originalTitle = obj.optString(origField),
                        year = year,
                        voteCount = obj.optInt("vote_count", 0),
                        popularity = obj.optDouble("popularity", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                        hasPoster = obj.optString("poster_path").isNotBlank(),
                        hasOverview = obj.optString("overview").isNotBlank(),
                    )
                )
            }
        }
    }

    private fun tmdbLanguage(): String =
        AppLanguageManager.effectiveTmdbLanguage(appContext)

    private fun fetchMovieMetadata(
        encodedKey: String,
        mediaKey: String,
        query: ParsedMediaQuery,
    ): MediaMetadata? {
        val encodedQuery = URLEncoder.encode(query.cleanTitle, "UTF-8")
        val yearParam = query.year?.let { "&year=$it" }.orEmpty()
        val lang = tmdbLanguage()
        var searchJson = httpGetJson(
            "$API_BASE/search/movie?api_key=$encodedKey&language=$lang&query=$encodedQuery$yearParam"
        )
        var candidates = extractRankCandidates(searchJson?.optJSONArray("results"), isTv = false).toMutableList()

        if (candidates.isEmpty() && query.year != null) {
            searchJson = httpGetJson(
                "$API_BASE/search/movie?api_key=$encodedKey&language=$lang&query=$encodedQuery"
            )
            candidates.addAll(extractRankCandidates(searchJson?.optJSONArray("results"), isTv = false))
        }

        MediaTitleParser.expandedSearchQueryIfAbbreviated(query.cleanTitle)?.let { expanded ->
            val encExp = URLEncoder.encode(expanded, "UTF-8")
            val extra = httpGetJson("$API_BASE/search/movie?api_key=$encodedKey&language=$lang&query=$encExp")
            candidates.addAll(extractRankCandidates(extra?.optJSONArray("results"), isTv = false))
        }

        val ranked = TmdbCandidateRanker.rank(candidates, query)
        val bestCand = ranked.firstOrNull()?.first ?: return null
        val movieId = bestCand.id

        val detail = httpGetJson(
            "$API_BASE/movie/$movieId?api_key=$encodedKey&language=$lang&append_to_response=credits"
        ) ?: return null

        var overview = detail.optString("overview").trim()
        if (overview.isBlank() && lang != "en-US") {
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
            title = detail.optString("title").ifBlank { bestCand.title.ifBlank { query.cleanTitle } },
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

    private fun fetchShowDetailById(encodedKey: String, tvId: Int, fallbackTitle: String): CachedShowInfo? {
        val lang = tmdbLanguage()
        val idKey = "$lang:$tvId"
        synchronized(transientCacheLock) { showByIdCache.get(idKey) }?.let { return it }
        val detail = httpGetJson(
            "$API_BASE/tv/$tvId?api_key=$encodedKey&language=$lang&append_to_response=credits"
        ) ?: return null

        var overview = detail.optString("overview").trim()
        if (overview.isBlank() && lang != "en-US") {
            val enDetail = httpGetJson("$API_BASE/tv/$tvId?api_key=$encodedKey&language=en-US")
            overview = enDetail?.optString("overview")?.trim().orEmpty()
        }

        val availSeasons = HashSet<Int>()
        val seasonsArr = detail.optJSONArray("seasons")
        if (seasonsArr != null) {
            for (i in 0 until seasonsArr.length()) {
                val sNum = seasonsArr.optJSONObject(i)?.optInt("season_number", -1) ?: -1
                if (sNum >= 0) availSeasons.add(sNum)
            }
        }
        val numSeasons = detail.optInt("number_of_seasons", availSeasons.size)

        val info = CachedShowInfo(
            id = tvId,
            name = detail.optString("name").ifBlank { fallbackTitle },
            originalName = detail.optString("original_name").takeIf { it.isNotBlank() },
            year = detail.optString("first_air_date").takeIf { it.length >= 4 }?.substring(0, 4),
            rating = detail.optDouble("vote_average", 0.0).takeIf { !it.isNaN() && it > 0.0 },
            genres = parseGenres(detail.optJSONArray("genres")),
            overview = overview,
            cast = parseTopCast(detail.optJSONObject("credits")?.optJSONArray("cast")),
            posterUrl = imageUrl(detail.optString("poster_path"), "w500"),
            backdropUrl = imageUrl(detail.optString("backdrop_path"), "w780"),
            availableSeasons = availSeasons,
            numberOfSeasons = numSeasons,
        )
        synchronized(transientCacheLock) { showByIdCache.put(idKey, info) }
        return info
    }

    private fun getOrFetchShow(encodedKey: String, query: ParsedMediaQuery): CachedShowInfo? {
        val normTitle = MediaTitleParser.expandCommonAbbreviations(MediaTitleParser.normalizeForMatch(query.cleanTitle))
        val seasonBucket = query.season?.let { if (it > 10) it.toString() else "std" }.orEmpty()
        val lang = tmdbLanguage()
        val cacheKey = "$lang|$normTitle|${query.year ?: ""}|$seasonBucket"
        synchronized(transientCacheLock) { showSummaryCache.get(cacheKey) }?.let { return it }

        val encoded = URLEncoder.encode(query.cleanTitle, "UTF-8")
        val yearParam = query.year?.let { "&first_air_date_year=$it" }.orEmpty()
        var searchJson = httpGetJson(
            "$API_BASE/search/tv?api_key=$encodedKey&language=$lang&query=$encoded$yearParam"
        )
        val candidates = extractRankCandidates(searchJson?.optJSONArray("results"), isTv = true).toMutableList()
        if (candidates.isEmpty() && query.year != null) {
            searchJson = httpGetJson(
                "$API_BASE/search/tv?api_key=$encodedKey&language=$lang&query=$encoded"
            )
            candidates.addAll(extractRankCandidates(searchJson?.optJSONArray("results"), isTv = true))
        }

        // Expand "Dr Who" -> also search "Doctor Who" and merge candidates
        MediaTitleParser.expandedSearchQueryIfAbbreviated(query.cleanTitle)?.let { expanded ->
            val encExp = URLEncoder.encode(expanded, "UTF-8")
            val extra = httpGetJson("$API_BASE/search/tv?api_key=$encodedKey&language=$lang&query=$encExp$yearParam")
            candidates.addAll(extractRankCandidates(extra?.optJSONArray("results"), isTv = true))
        }

        val ranked = TmdbCandidateRanker.rank(candidates, query)
        if (ranked.isEmpty()) return null

        var chosenInfo: CachedShowInfo? = null
        val reqSeason = query.season?.takeIf { it >= 1 }
        if (reqSeason != null && query.year == null && ranked.size > 1) {
            val topScore = ranked[0].second
            for ((cand, candScore) in ranked.take(3)) {
                if (topScore - candScore > 65.0) break
                val detail = fetchShowDetailById(encodedKey, cand.id, cand.title.ifBlank { query.cleanTitle }) ?: continue
                if (chosenInfo == null) chosenInfo = detail
                if (reqSeason in detail.availableSeasons || detail.numberOfSeasons >= reqSeason) {
                    chosenInfo = detail
                    break
                }
            }
        }
        val info = chosenInfo ?: fetchShowDetailById(
            encodedKey,
            ranked[0].first.id,
            ranked[0].first.title.ifBlank { query.cleanTitle },
        ) ?: return null

        synchronized(transientCacheLock) { showSummaryCache.put(cacheKey, info) }
        return info
    }

    private fun getOrFetchSeason(encodedKey: String, tvId: Int, season: Int): Map<Int, CachedEpisodeInfo> {
        val lang = tmdbLanguage()
        val seasonKey = "$lang:$tvId:$season"
        synchronized(transientCacheLock) { seasonDetailsCache.get(seasonKey) }?.let { return it }

        val json = httpGetJson("$API_BASE/tv/$tvId/season/$season?api_key=$encodedKey&language=$lang")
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
        synchronized(transientCacheLock) { seasonDetailsCache.put(seasonKey, parsed) }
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

    private fun publishMergedMapLocked() {
        val merged = LinkedHashMap<String, MediaMetadata>(localMetadata.size + externalMetadata.size)
        merged.putAll(localMetadata)
        merged.putAll(externalMetadata)
        _metadataMap.value = merged
    }

    private fun saveToCache(item: MediaMetadata, immediatePublish: Boolean = false) {
        synchronized(persistLock) {
            localMetadata[item.mediaKey] = item
            if (localMetadata.size > MAX_MEMORY_METADATA_ENTRIES) {
                val keysToDrop = localMetadata.entries
                    .sortedBy { it.value.fetchedAt }
                    .take(localMetadata.size - MAX_MEMORY_METADATA_ENTRIES)
                    .map { it.key }
                keysToDrop.forEach { localMetadata.remove(it) }
            }
            if (immediatePublish) {
                publishMergedMapLocked()
            }
        }
        if (!immediatePublish) {
            scheduleBatchedUiPublish()
        }
        scheduleDebouncedDiskPersist()
    }

    private fun scheduleBatchedUiPublish() {
        val existing = uiPublishJob
        if (existing != null && existing.isActive) return
        uiPublishJob = ioScope.launch {
            delay(250L)
            synchronized(persistLock) {
                publishMergedMapLocked()
            }
        }
    }

    private fun scheduleDebouncedDiskPersist() {
        diskPersistJob?.cancel()
        diskPersistJob = ioScope.launch {
            delay(1500L)
            val snapshot: List<MediaMetadata> = synchronized(persistLock) {
                localMetadata.values.toList()
            }
            runCatching {
                cacheFile.parentFile?.mkdirs()
                val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
                tmp.writeText(MetadataCacheCodec.encode(snapshot), Charsets.UTF_8)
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
        private const val MAX_NEGATIVE_CACHE_ENTRIES = 2000
    }
}
