package fr.zakiev.player.ui.library

import fr.zakiev.player.data.LibrarySortOrder
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.model.RemoteMediaItem
import fr.zakiev.player.model.VideoItem
import fr.zakiev.player.util.MediaTitleParser
import fr.zakiev.player.util.NaturalOrderComparator

sealed interface LocalCatalogEntry {
    val stableKey: String
    val sortTitle: String
    val sortRecentEpochSec: Long
    val sortRating: Double
    val sortYear: Int

    data class Movie(
        val video: VideoItem,
        val metadata: MediaMetadata?,
    ) : LocalCatalogEntry {
        override val stableKey: String = "lmov:${video.id}"
        override val sortTitle: String = metadata?.title?.ifBlank { video.title } ?: video.title
        override val sortRecentEpochSec: Long = video.dateModifiedSec
        override val sortRating: Double = metadata?.rating ?: -1.0
        override val sortYear: Int = metadata?.year?.toIntOrNull() ?: 0
    }

    data class Series(
        val seriesKey: String,
        val title: String,
        val year: String?,
        val rating: Double?,
        val genres: List<String>,
        val overview: String,
        val posterUrl: String?,
        val backdropUrl: String?,
        val seasons: List<LocalSeasonGroup>,
    ) : LocalCatalogEntry {
        override val stableKey: String = "lser:$seriesKey"
        override val sortTitle: String = title
        override val sortRecentEpochSec: Long = seasons.maxOfOrNull { s ->
            s.episodes.maxOfOrNull { it.video.dateModifiedSec } ?: 0L
        } ?: 0L
        override val sortRating: Double = rating ?: -1.0
        override val sortYear: Int = year?.toIntOrNull() ?: 0
        val episodeCount: Int get() = seasons.sumOf { it.episodes.size }
        val previewVideo: VideoItem get() = seasons.first().episodes.first().video
    }
}

data class LocalSeasonGroup(
    val seasonNumber: Int,
    val episodes: List<LocalEpisodeEntry>,
)

data class LocalEpisodeEntry(
    val video: VideoItem,
    val metadata: MediaMetadata?,
    val seasonNumber: Int,
    val episodeNumber: Int,
)

sealed interface RemoteCatalogEntry {
    val stableKey: String
    val sortTitle: String
    val sortRecentEpochSec: Long
    val sortRating: Double
    val sortYear: Int

    data class Movie(
        val item: RemoteMediaItem,
    ) : RemoteCatalogEntry {
        override val stableKey: String = "rmov:${item.id}"
        override val sortTitle: String = item.tmdb?.title?.ifBlank { item.title } ?: item.title
        override val sortRecentEpochSec: Long = item.addedAtSec
        override val sortRating: Double = item.tmdb?.rating ?: -1.0
        override val sortYear: Int = item.tmdb?.year?.toIntOrNull() ?: 0
    }

    data class Series(
        val seriesKey: String,
        val title: String,
        val year: String?,
        val rating: Double?,
        val genres: List<String>,
        val overview: String,
        val posterUrl: String?,
        val backdropUrl: String?,
        val seasons: List<RemoteSeasonGroup>,
    ) : RemoteCatalogEntry {
        override val stableKey: String = "rser:$seriesKey"
        override val sortTitle: String = title
        override val sortRecentEpochSec: Long = seasons.maxOfOrNull { s ->
            s.episodes.maxOfOrNull { it.item.addedAtSec } ?: 0L
        } ?: 0L
        override val sortRating: Double = rating ?: -1.0
        override val sortYear: Int = year?.toIntOrNull() ?: 0
        val episodeCount: Int get() = seasons.sumOf { it.episodes.size }
        val onlineCount: Int get() = seasons.sumOf { s -> s.episodes.count { it.item.isAvailable } }
        val offlineCount: Int get() = episodeCount - onlineCount
    }
}

data class RemoteSeasonGroup(
    val seasonNumber: Int,
    val episodes: List<RemoteEpisodeEntry>,
) {
    val onlineCount: Int get() = episodes.count { it.item.isAvailable }
}

data class RemoteEpisodeEntry(
    val item: RemoteMediaItem,
    val seasonNumber: Int,
    val episodeNumber: Int,
)

object CatalogGrouper {

    private data class EpisodeTag(
        val seriesKey: String,
        val normTitle: String,
        val seriesTitle: String,
        val seasonNumber: Int,
        val episodeNumber: Int,
    )

    private fun normalizedSeriesKey(rawTitle: String): String =
        MediaTitleParser.expandCommonAbbreviations(MediaTitleParser.normalizeForMatch(rawTitle))

    private fun classifyEpisode(
        fileName: String,
        fallbackTitle: String,
        folderName: String?,
        parentFolderName: String?,
        meta: MediaMetadata?,
    ): EpisodeTag? {
        val parsed = MediaTitleParser.parse(fileName, folderName, parentFolderName)
        if (meta != null && meta.isEpisode && (meta.seasonNumber != null || parsed.season != null)) {
            val sTitle = meta.title.ifBlank { parsed.cleanTitle.ifBlank { fallbackTitle } }
            val norm = normalizedSeriesKey(sTitle)
            val key = if (meta.tmdbId > 0) "tmdb:${meta.tmdbId}" else "title:$norm"
            return EpisodeTag(
                seriesKey = key,
                normTitle = norm,
                seriesTitle = sTitle,
                seasonNumber = meta.seasonNumber ?: parsed.season ?: 1,
                episodeNumber = meta.episodeNumber ?: parsed.episode ?: 0,
            )
        }
        if (parsed.isEpisode && parsed.cleanTitle.length >= 2) {
            val norm = normalizedSeriesKey(parsed.cleanTitle)
            return EpisodeTag(
                seriesKey = "title:$norm",
                normTitle = norm,
                seriesTitle = parsed.cleanTitle,
                seasonNumber = parsed.season ?: 1,
                episodeNumber = parsed.episode ?: 0,
            )
        }
        return null
    }

    fun groupLocal(
        videos: List<VideoItem>,
        metadataMap: Map<String, MediaMetadata>,
    ): List<LocalCatalogEntry> {
        val tagged = videos.map { video ->
            val meta = metadataMap[video.mediaKey]
            val parentFolder = MediaTitleParser.extractParentFolderName(video.folderPath)
            val epTag = classifyEpisode(
                fileName = video.displayName,
                fallbackTitle = video.title,
                folderName = video.folderName,
                parentFolderName = parentFolder,
                meta = meta,
            )
            Triple(video, meta, epTag)
        }

        val tmdbKeyByNormTitle = HashMap<String, String>()
        tagged.forEach { (_, _, epTag) ->
            if (epTag != null && epTag.seriesKey.startsWith("tmdb:") && epTag.normTitle.isNotBlank()) {
                tmdbKeyByNormTitle.putIfAbsent(epTag.normTitle, epTag.seriesKey)
            }
        }

        class MutableLocalSeries(
            val seriesKey: String,
            var title: String,
            var tmdbId: Int = 0,
            var year: String? = null,
            var rating: Double? = null,
            var genres: List<String> = emptyList(),
            var overview: String = "",
            var posterUrl: String? = null,
            var backdropUrl: String? = null,
            val seasons: MutableMap<Int, MutableList<LocalEpisodeEntry>> = LinkedHashMap(),
        )

        val seriesMap = LinkedHashMap<String, MutableLocalSeries>()
        val movies = ArrayList<LocalCatalogEntry.Movie>()

        tagged.forEach { (video, meta, epTag) ->
            if (epTag == null) {
                movies.add(LocalCatalogEntry.Movie(video = video, metadata = meta))
                return@forEach
            }
            val mergedKey = if (epTag.seriesKey.startsWith("title:")) {
                tmdbKeyByNormTitle[epTag.normTitle] ?: epTag.seriesKey
            } else {
                epTag.seriesKey
            }

            val group = seriesMap.getOrPut(mergedKey) {
                MutableLocalSeries(seriesKey = mergedKey, title = epTag.seriesTitle)
            }
            if (meta != null) {
                if (group.posterUrl.isNullOrBlank() && !meta.posterUrl.isNullOrBlank()) group.posterUrl = meta.posterUrl
                if (group.backdropUrl.isNullOrBlank() && !meta.backdropUrl.isNullOrBlank()) group.backdropUrl = meta.backdropUrl
                if (group.year.isNullOrBlank() && !meta.year.isNullOrBlank()) group.year = meta.year
                if (group.rating == null && meta.rating != null) group.rating = meta.rating
                if (group.genres.isEmpty() && meta.genres.isNotEmpty()) group.genres = meta.genres
                if (group.overview.isBlank() && meta.overview.isNotBlank()) group.overview = meta.overview
                if (meta.title.isNotBlank() && (group.tmdbId == 0 || group.tmdbId == meta.tmdbId)) {
                    group.title = meta.title
                    group.tmdbId = meta.tmdbId
                }
            }
            group.seasons
                .getOrPut(epTag.seasonNumber) { ArrayList() }
                .add(
                    LocalEpisodeEntry(
                        video = video,
                        metadata = meta,
                        seasonNumber = epTag.seasonNumber,
                        episodeNumber = epTag.episodeNumber,
                    )
                )
        }

        val seriesEntries = seriesMap.values.map { s ->
            val sortedSeasons = s.seasons.entries
                .sortedBy { it.key }
                .map { (seasonNum, eps) ->
                    val sortedEps = eps.sortedWith(
                        compareBy<LocalEpisodeEntry> { it.episodeNumber }
                            .thenComparator { a, b -> NaturalOrderComparator.compare(a.video.displayName, b.video.displayName) }
                    )
                    LocalSeasonGroup(seasonNumber = seasonNum, episodes = sortedEps)
                }
            LocalCatalogEntry.Series(
                seriesKey = s.seriesKey,
                title = s.title,
                year = s.year,
                rating = s.rating,
                genres = s.genres,
                overview = s.overview,
                posterUrl = s.posterUrl,
                backdropUrl = s.backdropUrl,
                seasons = sortedSeasons,
            )
        }

        return (seriesEntries + movies).sortedWith { a, b ->
            NaturalOrderComparator.compare(a.sortTitle, b.sortTitle)
        }
    }

    fun groupRemote(items: List<RemoteMediaItem>): List<RemoteCatalogEntry> {
        val tagged = items.map { item ->
            val folderParts = item.folderName.split(" • ")
            val folderName = folderParts.lastOrNull()
            val parentFolder = if (folderParts.size >= 2) folderParts.first() else null
            val epTag = classifyEpisode(
                fileName = item.fileName,
                fallbackTitle = item.title,
                folderName = folderName,
                parentFolderName = parentFolder,
                meta = item.tmdb,
            )
            item to epTag
        }

        val tmdbKeyByNormTitle = HashMap<String, String>()
        tagged.forEach { (_, epTag) ->
            if (epTag != null && epTag.seriesKey.startsWith("tmdb:") && epTag.normTitle.isNotBlank()) {
                tmdbKeyByNormTitle.putIfAbsent(epTag.normTitle, epTag.seriesKey)
            }
        }

        class MutableRemoteSeries(
            val seriesKey: String,
            var title: String,
            var tmdbId: Int = 0,
            var year: String? = null,
            var rating: Double? = null,
            var genres: List<String> = emptyList(),
            var overview: String = "",
            var posterUrl: String? = null,
            var backdropUrl: String? = null,
            val seasons: MutableMap<Int, MutableList<RemoteEpisodeEntry>> = LinkedHashMap(),
        )

        val seriesMap = LinkedHashMap<String, MutableRemoteSeries>()
        val movies = ArrayList<RemoteCatalogEntry.Movie>()

        tagged.forEach { (item, epTag) ->
            if (epTag == null) {
                movies.add(RemoteCatalogEntry.Movie(item = item))
                return@forEach
            }
            val mergedKey = if (epTag.seriesKey.startsWith("title:")) {
                tmdbKeyByNormTitle[epTag.normTitle] ?: epTag.seriesKey
            } else {
                epTag.seriesKey
            }

            val group = seriesMap.getOrPut(mergedKey) {
                MutableRemoteSeries(seriesKey = mergedKey, title = epTag.seriesTitle)
            }
            val meta = item.tmdb
            if (meta != null) {
                if (group.posterUrl.isNullOrBlank() && !meta.posterUrl.isNullOrBlank()) group.posterUrl = meta.posterUrl
                if (group.backdropUrl.isNullOrBlank() && !meta.backdropUrl.isNullOrBlank()) group.backdropUrl = meta.backdropUrl
                if (group.year.isNullOrBlank() && !meta.year.isNullOrBlank()) group.year = meta.year
                if (group.rating == null && meta.rating != null) group.rating = meta.rating
                if (group.genres.isEmpty() && meta.genres.isNotEmpty()) group.genres = meta.genres
                if (group.overview.isBlank() && meta.overview.isNotBlank()) group.overview = meta.overview
                if (meta.title.isNotBlank() && (group.tmdbId == 0 || group.tmdbId == meta.tmdbId)) {
                    group.title = meta.title
                    group.tmdbId = meta.tmdbId
                }
            }
            group.seasons
                .getOrPut(epTag.seasonNumber) { ArrayList() }
                .add(
                    RemoteEpisodeEntry(
                        item = item,
                        seasonNumber = epTag.seasonNumber,
                        episodeNumber = epTag.episodeNumber,
                    )
                )
        }

        val seriesEntries = seriesMap.values.map { s ->
            val sortedSeasons = s.seasons.entries
                .sortedBy { it.key }
                .map { (seasonNum, eps) ->
                    val sortedEps = eps.sortedWith(
                        compareBy<RemoteEpisodeEntry> { it.episodeNumber }
                            .thenComparator { a, b -> NaturalOrderComparator.compare(a.item.fileName, b.item.fileName) }
                    )
                    RemoteSeasonGroup(seasonNumber = seasonNum, episodes = sortedEps)
                }
            RemoteCatalogEntry.Series(
                seriesKey = s.seriesKey,
                title = s.title,
                year = s.year,
                rating = s.rating,
                genres = s.genres,
                overview = s.overview,
                posterUrl = s.posterUrl,
                backdropUrl = s.backdropUrl,
                seasons = sortedSeasons,
            )
        }

        return (seriesEntries + movies).sortedWith { a, b ->
            NaturalOrderComparator.compare(a.sortTitle, b.sortTitle)
        }
    }

    fun sortLocal(entries: List<LocalCatalogEntry>, order: LibrarySortOrder): List<LocalCatalogEntry> =
        when (order) {
            LibrarySortOrder.TITLE -> entries.sortedWith { a, b ->
                NaturalOrderComparator.compare(a.sortTitle, b.sortTitle)
            }
            LibrarySortOrder.RECENT -> entries.sortedWith(
                compareByDescending<LocalCatalogEntry> { it.sortRecentEpochSec }
                    .thenComparator { a, b -> NaturalOrderComparator.compare(a.sortTitle, b.sortTitle) }
            )
            LibrarySortOrder.RATING -> entries.sortedWith(
                compareByDescending<LocalCatalogEntry> { it.sortRating }
                    .thenComparator { a, b -> NaturalOrderComparator.compare(a.sortTitle, b.sortTitle) }
            )
            LibrarySortOrder.YEAR -> entries.sortedWith(
                compareByDescending<LocalCatalogEntry> { it.sortYear }
                    .thenComparator { a, b -> NaturalOrderComparator.compare(a.sortTitle, b.sortTitle) }
            )
        }

    fun sortRemote(entries: List<RemoteCatalogEntry>, order: LibrarySortOrder): List<RemoteCatalogEntry> =
        when (order) {
            LibrarySortOrder.TITLE -> entries.sortedWith { a, b ->
                NaturalOrderComparator.compare(a.sortTitle, b.sortTitle)
            }
            LibrarySortOrder.RECENT -> entries.sortedWith(
                compareByDescending<RemoteCatalogEntry> { it.sortRecentEpochSec }
                    .thenComparator { a, b -> NaturalOrderComparator.compare(a.sortTitle, b.sortTitle) }
            )
            LibrarySortOrder.RATING -> entries.sortedWith(
                compareByDescending<RemoteCatalogEntry> { it.sortRating }
                    .thenComparator { a, b -> NaturalOrderComparator.compare(a.sortTitle, b.sortTitle) }
            )
            LibrarySortOrder.YEAR -> entries.sortedWith(
                compareByDescending<RemoteCatalogEntry> { it.sortYear }
                    .thenComparator { a, b -> NaturalOrderComparator.compare(a.sortTitle, b.sortTitle) }
            )
        }
}
