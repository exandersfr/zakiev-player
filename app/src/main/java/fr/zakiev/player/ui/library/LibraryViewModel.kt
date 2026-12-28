package fr.zakiev.player.ui.library

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.zakiev.player.BuildConfig
import fr.zakiev.player.R
import fr.zakiev.player.ZakievApp
import fr.zakiev.player.data.DurationFilterConfig
import fr.zakiev.player.data.LibrarySortOrder
import fr.zakiev.player.data.RemoteLibraryResult
import fr.zakiev.player.data.ResumePolicy
import fr.zakiev.player.model.DiscoveredServer
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.model.PlaybackRecord
import fr.zakiev.player.model.RemoteMediaItem
import fr.zakiev.player.model.ServerConnectionConfig
import fr.zakiev.player.model.VideoFolder
import fr.zakiev.player.model.VideoItem
import fr.zakiev.player.ui.tv.TvDeviceDetector
import fr.zakiev.player.util.AppLanguage
import fr.zakiev.player.util.AudioLanguagePreference
import fr.zakiev.player.util.MediaTitleParser
import fr.zakiev.player.util.NaturalOrderComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibrarySource { LOCAL, SERVER }
enum class LibraryTab { VIDEOS, FOLDERS }
enum class LocalFilter { ALL, MOVIES, SERIES }
enum class RemoteFilter { ALL, MOVIES, SERIES, ONLINE, OFFLINE }

data class RemotePlaylistResolution(
    val items: List<RemoteMediaItem>,
    val isSeries: Boolean,
    val folderLabel: String,
)

data class LibraryUiState(
    val source: LibrarySource = LibrarySource.LOCAL,
    val isScanning: Boolean = false,
    val videos: List<VideoItem> = emptyList(),
    val folders: List<VideoFolder> = emptyList(),
    val historyMap: Map<String, PlaybackRecord> = emptyMap(),
    val metadataMap: Map<String, MediaMetadata> = emptyMap(),
    val continueWatching: List<PlaybackRecord> = emptyList(),
    val selectedFolderPath: String? = null,
    val localFilter: LocalFilter = LocalFilter.ALL,
    val durationFilter: DurationFilterConfig = DurationFilterConfig(),
    val manualZoomEnabled: Boolean = false,
    val preferredAudioLanguage: AudioLanguagePreference = AudioLanguagePreference.AUTO,
    val appLanguage: AppLanguage = AppLanguage.AUTO,
    val autoPlayNextEpisode: Boolean = true,
    val librarySortOrder: LibrarySortOrder = LibrarySortOrder.TITLE,
    val selectedLocalSeriesKey: String? = null,
    val selectedLocalSeasonNumber: Int? = null,
    val searchQuery: String = "",
    val activeTab: LibraryTab = LibraryTab.VIDEOS,
    // Zakiev Bridge PC state
    val serverConfig: ServerConnectionConfig = ServerConnectionConfig(),
    val isLoadingServer: Boolean = false,
    val serverConnected: Boolean = false,
    val serverError: String? = null,
    val remoteItems: List<RemoteMediaItem> = emptyList(),
    val remoteFilter: RemoteFilter = RemoteFilter.ALL,
    val selectedRemoteFolder: String? = null,
    val selectedRemoteSeriesKey: String? = null,
    val selectedRemoteSeasonNumber: Int? = null,
    val isDiscoveringServers: Boolean = false,
    val discoveredServers: List<DiscoveredServer> = emptyList(),
    // Precomputed derived catalog fields (computed off the Main Thread in LibraryViewModel)
    val durationFilteredVideos: List<VideoItem> = emptyList(),
    val hiddenByDurationCount: Int = 0,
    val visibleFolders: List<VideoFolder> = emptyList(),
    val filteredVideos: List<VideoItem> = emptyList(),
    val allGroupedLocalEntries: List<LocalCatalogEntry> = emptyList(),
    val groupedLocalEntries: List<LocalCatalogEntry> = emptyList(),
    val activeLocalSeries: LocalCatalogEntry.Series? = null,
    val remoteFolders: List<String> = emptyList(),
    val allGroupedRemoteEntries: List<RemoteCatalogEntry> = emptyList(),
    val groupedRemoteEntries: List<RemoteCatalogEntry> = emptyList(),
    val activeRemoteSeries: RemoteCatalogEntry.Series? = null,
    val remoteOnlineCount: Int = 0,
    val remoteOfflineCount: Int = 0,
    val remoteContinueWatching: List<RemoteMediaItem> = emptyList(),
) {
    val canNavigateBack: Boolean
        get() = if (source == LibrarySource.SERVER) {
            selectedRemoteSeriesKey != null
        } else {
            selectedLocalSeriesKey != null
        }
}

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ZakievApp
    private val isTvDevice = TvDeviceDetector.isTv(app)

    private fun buildInitialUiState(): LibraryUiState {
        val durFilter = app.durationFilterStore.config.value
        val serverCfg = app.remoteServerClient.config.value
        val playerPrefs = app.playerPreferencesStore.preferences.value
        val history = app.historyStore.records.value
        val resumable = history.values
            .filter {
                !it.mediaKey.startsWith("remote:") &&
                    ResumePolicy.shouldResume(it.positionMs, it.durationMs)
            }
            .sortedByDescending { it.lastPlayedAt }
            .take(12)
        return LibraryUiState(
            source = if (isTvDevice) LibrarySource.SERVER else LibrarySource.LOCAL,
            historyMap = history,
            continueWatching = resumable,
            durationFilter = durFilter,
            manualZoomEnabled = playerPrefs.manualZoomEnabled,
            preferredAudioLanguage = playerPrefs.preferredAudioLanguage,
            appLanguage = playerPrefs.appLanguage,
            autoPlayNextEpisode = playerPrefs.autoPlayNextEpisode,
            librarySortOrder = playerPrefs.librarySortOrder,
            serverConfig = serverCfg,
        )
    }

    private val _localState = MutableStateFlow(buildInitialUiState())
    private var scanJob: Job? = null
    private var remoteRefreshJob: Job? = null
    private var lastLocalScanElapsedMs: Long = 0L
    private var lastRemoteRefreshElapsedMs: Long = 0L

    // Stage 1: Heavy catalog filtering & series grouping run on Dispatchers.Default, decoupled from history ticks!
    private val catalogStateFlow = combine(
        _localState,
        app.tmdbRepository.metadataMap,
        app.remoteServerClient.config,
        app.durationFilterStore.config,
    ) { local, metadata, serverCfg, durFilter ->
        val durationFiltered = local.videos.filter { durFilter.matches(it.durationMs) }
        val hiddenCount = (local.videos.size - durationFiltered.size).coerceAtLeast(0)

        val visibleFolders = if (!durFilter.enabled) {
            local.folders
        } else {
            durationFiltered
                .groupBy { it.folderPath }
                .map { (path, items) ->
                    VideoFolder(
                        name = items.first().folderName,
                        path = path,
                        videoCount = items.size,
                        totalDurationMs = items.sumOf { it.durationMs.coerceAtLeast(0L) },
                        previewVideo = items.first(),
                    )
                }
                .sortedWith { a, b -> NaturalOrderComparator.compare(a.name, b.name) }
        }

        val query = local.searchQuery.trim()
        val filteredLocalRaw = durationFiltered.filter { video ->
            val matchesFolder = local.selectedFolderPath == null || video.folderPath == local.selectedFolderPath
            val meta = metadata[video.mediaKey]
            val matchesQuery = query.isEmpty() ||
                video.title.contains(query, ignoreCase = true) ||
                video.folderName.contains(query, ignoreCase = true) ||
                video.extension.contains(query, ignoreCase = true) ||
                (meta?.title?.contains(query, ignoreCase = true) == true) ||
                (meta?.episodeTitle?.contains(query, ignoreCase = true) == true)
            matchesFolder && matchesQuery
        }
        val filteredVideos = if (local.selectedFolderPath != null) {
            filteredLocalRaw.sortedWith { a, b -> NaturalOrderComparator.compare(a.displayName, b.displayName) }
        } else {
            filteredLocalRaw
        }

        val allGroupedLocal = CatalogGrouper.groupLocal(durationFiltered, metadata)
        val groupedLocalBase = if (local.selectedFolderPath == null && query.isEmpty()) {
            allGroupedLocal
        } else {
            CatalogGrouper.groupLocal(filteredVideos, metadata)
        }
        val groupedLocal = when (local.localFilter) {
            LocalFilter.ALL -> groupedLocalBase
            LocalFilter.MOVIES -> groupedLocalBase.filterIsInstance<LocalCatalogEntry.Movie>()
            LocalFilter.SERIES -> groupedLocalBase.filterIsInstance<LocalCatalogEntry.Series>()
        }
        val activeLocalSeries = local.selectedLocalSeriesKey?.let { key ->
            val allSeries = allGroupedLocal.filterIsInstance<LocalCatalogEntry.Series>()
            allSeries.firstOrNull { it.seriesKey == key } ?: run {
                // Keep series screen open when TMDB resolves mid-navigation and upgrades key from "title:..." -> "tmdb:..."
                if (key.startsWith("title:")) {
                    val targetNorm = key.removePrefix("title:")
                    allSeries.firstOrNull { s ->
                        val normTitle = MediaTitleParser.expandCommonAbbreviations(MediaTitleParser.normalizeForMatch(s.title))
                        normTitle == targetNorm || s.seasons.any { season ->
                            season.episodes.any { ep ->
                                val parsed = MediaTitleParser.parse(ep.video.displayName, ep.video.folderName, MediaTitleParser.extractParentFolderName(ep.video.folderPath))
                                MediaTitleParser.expandCommonAbbreviations(MediaTitleParser.normalizeForMatch(parsed.cleanTitle)) == targetNorm
                            }
                        }
                    }
                } else {
                    null
                }
            }
        }

        val remoteFolders = local.remoteItems
            .map { it.folderName }
            .distinct()
            .sortedWith(NaturalOrderComparator)
        val allGroupedRemote = CatalogGrouper.groupRemote(local.remoteItems)

        val needsRemoteSubset = query.isNotEmpty() ||
            local.selectedRemoteFolder != null ||
            local.remoteFilter == RemoteFilter.ONLINE ||
            local.remoteFilter == RemoteFilter.OFFLINE
        val groupedRemoteBase = if (!needsRemoteSubset) {
            allGroupedRemote
        } else {
            val baseItems = local.remoteItems.filter { item ->
                val matchesAvailability = when (local.remoteFilter) {
                    RemoteFilter.ONLINE -> item.isAvailable
                    RemoteFilter.OFFLINE -> !item.isAvailable
                    else -> true
                }
                val matchesFolder = local.selectedRemoteFolder == null || item.folderName == local.selectedRemoteFolder
                val matchesQuery = query.isEmpty() ||
                    item.title.contains(query, ignoreCase = true) ||
                    item.displayTitle.contains(query, ignoreCase = true) ||
                    item.folderName.contains(query, ignoreCase = true) ||
                    item.fileName.contains(query, ignoreCase = true) ||
                    (item.tmdb?.title?.contains(query, ignoreCase = true) == true)
                matchesAvailability && matchesFolder && matchesQuery
            }
            CatalogGrouper.groupRemote(baseItems)
        }
        val groupedRemote = when (local.remoteFilter) {
            RemoteFilter.MOVIES -> groupedRemoteBase.filterIsInstance<RemoteCatalogEntry.Movie>()
            RemoteFilter.SERIES -> groupedRemoteBase.filterIsInstance<RemoteCatalogEntry.Series>()
            else -> groupedRemoteBase
        }
        val activeRemoteSeries = local.selectedRemoteSeriesKey?.let { key ->
            allGroupedRemote
                .filterIsInstance<RemoteCatalogEntry.Series>()
                .firstOrNull { it.seriesKey == key }
        }
        val remoteOnlineCount = local.remoteItems.count { it.isAvailable }
        val remoteOfflineCount = (local.remoteItems.size - remoteOnlineCount).coerceAtLeast(0)

        local.copy(
            metadataMap = metadata,
            serverConfig = serverCfg,
            durationFilter = durFilter,
            durationFilteredVideos = durationFiltered,
            hiddenByDurationCount = hiddenCount,
            visibleFolders = visibleFolders,
            filteredVideos = filteredVideos,
            allGroupedLocalEntries = allGroupedLocal,
            groupedLocalEntries = groupedLocal,
            activeLocalSeries = activeLocalSeries,
            remoteFolders = remoteFolders,
            allGroupedRemoteEntries = allGroupedRemote,
            groupedRemoteEntries = groupedRemote,
            activeRemoteSeries = activeRemoteSeries,
            remoteOnlineCount = remoteOnlineCount,
            remoteOfflineCount = remoteOfflineCount,
        )
    }.flowOn(Dispatchers.Default)

    // Stage 1b: Sort catalog only when catalog OR librarySortOrder changes (NOT on every 15s history tick!)
    private val sortedCatalogFlow = combine(
        catalogStateFlow,
        app.playerPreferencesStore.preferences.map { it.librarySortOrder }.distinctUntilChanged(),
    ) { catalogState, sortOrder ->
        catalogState.copy(
            librarySortOrder = sortOrder,
            groupedLocalEntries = CatalogGrouper.sortLocal(catalogState.groupedLocalEntries, sortOrder),
            groupedRemoteEntries = CatalogGrouper.sortRemote(catalogState.groupedRemoteEntries, sortOrder),
        )
    }.flowOn(Dispatchers.Default)

    // Stage 2: Lightweight history + player preferences merge (does NOT re-run CatalogGrouper or sort!)
    val uiState: StateFlow<LibraryUiState> = combine(
        sortedCatalogFlow,
        app.historyStore.records,
        app.playerPreferencesStore.preferences,
    ) { catalogState, history, playerPrefs ->
        val resumable = history.values
            .filter {
                !it.mediaKey.startsWith("remote:") &&
                    ResumePolicy.shouldResume(it.positionMs, it.durationMs)
            }
            .sortedByDescending { it.lastPlayedAt }
            .take(12)

        val remoteResumable = catalogState.remoteItems
            .filter { item ->
                if (!item.isAvailable) return@filter false
                val rec = history[item.mediaKey]
                val remoteUpdatedMs = item.progressUpdatedAtSec * 1000L
                val (pos, dur) = if (rec != null && rec.durationMs > 0L && (remoteUpdatedMs == 0L || rec.lastPlayedAt >= remoteUpdatedMs)) {
                    rec.positionMs to rec.durationMs
                } else {
                    item.progressPositionMs to item.progressDurationMs
                }
                ResumePolicy.shouldResume(pos, dur)
            }
            .sortedByDescending { item ->
                maxOf(history[item.mediaKey]?.lastPlayedAt ?: 0L, item.progressUpdatedAtSec * 1000L)
            }
            .take(12)

        catalogState.copy(
            historyMap = history,
            manualZoomEnabled = playerPrefs.manualZoomEnabled,
            preferredAudioLanguage = playerPrefs.preferredAudioLanguage,
            appLanguage = playerPrefs.appLanguage,
            autoPlayNextEpisode = playerPrefs.autoPlayNextEpisode,
            continueWatching = resumable,
            remoteContinueWatching = remoteResumable,
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = buildInitialUiState(),
        )

    init {
        if (app.remoteServerClient.config.value.isConfigured) {
            refreshRemoteLibrary()
        } else if (isTvDevice) {
            discoverServers()
        }
    }

    fun setSource(source: LibrarySource) {
        _localState.update {
            it.copy(
                source = source,
                selectedLocalSeriesKey = null,
                selectedLocalSeasonNumber = null,
                selectedRemoteSeriesKey = null,
                selectedRemoteSeasonNumber = null,
            )
        }
        if (source == LibrarySource.SERVER && app.remoteServerClient.config.value.isConfigured) {
            refreshRemoteLibrary(force = false)
        }
    }

    fun refreshLibraryIfStale(cooldownMs: Long = 30_000L) {
        val now = SystemClock.elapsedRealtime()
        if (lastLocalScanElapsedMs == 0L || now - lastLocalScanElapsedMs >= cooldownMs) {
            refreshLibrary(includeRemote = now - lastRemoteRefreshElapsedMs >= cooldownMs)
        }
    }

    fun refreshLibrary(includeRemote: Boolean = true) {
        if (scanJob?.isActive == true) {
            if (includeRemote && app.remoteServerClient.config.value.isConfigured) {
                refreshRemoteLibrary(force = true)
            }
            return
        }
        scanJob = viewModelScope.launch {
            _localState.update { it.copy(isScanning = true) }
            val result = app.videoScanner.scan()
            lastLocalScanElapsedMs = SystemClock.elapsedRealtime()
            _localState.update {
                it.copy(
                    isScanning = false,
                    videos = result.videos,
                    folders = result.folders,
                )
            }
            val activeFilter = app.durationFilterStore.config.value
            result.videos
                .filter { activeFilter.matches(it.durationMs) }
                .take(40)
                .forEach { video ->
                    app.tmdbRepository.prefetchAsync(
                        mediaKey = video.mediaKey,
                        fileNameOrTitle = video.displayName,
                        folderName = video.folderName,
                        parentFolderName = MediaTitleParser.extractParentFolderName(video.folderPath),
                    )
                }
        }
        if (includeRemote && app.remoteServerClient.config.value.isConfigured) {
            refreshRemoteLibrary(force = true)
        }
    }

    fun refreshRemoteLibrary(force: Boolean = true) {
        val now = SystemClock.elapsedRealtime()
        if (!force && lastRemoteRefreshElapsedMs > 0L && now - lastRemoteRefreshElapsedMs < 20_000L) {
            return
        }
        if (remoteRefreshJob?.isActive == true) return
        remoteRefreshJob = viewModelScope.launch {
            _localState.update { it.copy(isLoadingServer = true, serverError = null) }
            when (val res = app.remoteServerClient.fetchLibrary()) {
                is RemoteLibraryResult.Success -> {
                    lastRemoteRefreshElapsedMs = SystemClock.elapsedRealtime()
                    app.tmdbRepository.putExternalMetadata(res.items.mapNotNull { it.tmdb })
                    val baseUrl = app.remoteServerClient.config.value.baseUrl
                    viewModelScope.launch(Dispatchers.IO) {
                        app.historyStore.reconcileRemoteProgress(res.items, baseUrl, res.serverTimeSecs)
                    }
                    _localState.update {
                        it.copy(
                            isLoadingServer = false,
                            serverConnected = true,
                            serverError = null,
                            remoteItems = res.items,
                        )
                    }
                }
                is RemoteLibraryResult.AuthError -> {
                    _localState.update {
                        it.copy(
                            isLoadingServer = false,
                            serverConnected = false,
                            serverError = res.message,
                        )
                    }
                }
                is RemoteLibraryResult.NetworkError -> {
                    _localState.update {
                        it.copy(
                            isLoadingServer = false,
                            serverConnected = false,
                            serverError = res.message,
                        )
                    }
                }
            }
        }
    }

    fun discoverServers() {
        viewModelScope.launch {
            _localState.update { it.copy(isDiscoveringServers = true) }
            val found = app.remoteServerClient.discoverLanServers()
            _localState.update {
                it.copy(
                    isDiscoveringServers = false,
                    discoveredServers = found,
                )
            }
        }
    }

    fun connectToServer(rawUrl: String, pin: String, onConnected: () -> Unit = {}) {
        viewModelScope.launch {
            _localState.update { it.copy(isLoadingServer = true, serverError = null) }
            val normalized = app.remoteServerClient.normalizeBaseUrl(rawUrl)
            if (normalized == null) {
                _localState.update {
                    it.copy(
                        isLoadingServer = false,
                        serverConnected = false,
                        serverError = app.getString(R.string.server_err_invalid_url_hint),
                    )
                }
                return@launch
            }
            val ping = app.remoteServerClient.ping(normalized)
            if (ping == null) {
                _localState.update {
                    it.copy(
                        isLoadingServer = false,
                        serverConnected = false,
                        serverError = app.getString(R.string.server_err_cannot_reach, normalized),
                    )
                }
                return@launch
            }
            if (ping.minClientApiVersion > fr.zakiev.player.data.RemoteServerClient.CLIENT_API_VERSION) {
                _localState.update {
                    it.copy(
                        isLoadingServer = false,
                        serverConnected = false,
                        serverError = app.getString(R.string.server_err_client_update_required),
                    )
                }
                return@launch
            }

            when (val res = app.remoteServerClient.fetchLibrary(normalized, pin, expectedServerId = ping.serverId)) {
                is RemoteLibraryResult.Success -> {
                    app.tmdbRepository.putExternalMetadata(res.items.mapNotNull { it.tmdb })
                    viewModelScope.launch(Dispatchers.IO) {
                        app.historyStore.reconcileRemoteProgress(res.items, normalized, res.serverTimeSecs)
                    }
                    _localState.update {
                        it.copy(
                            source = LibrarySource.SERVER,
                            isLoadingServer = false,
                            serverConnected = true,
                            serverError = null,
                            remoteItems = res.items,
                            selectedRemoteSeriesKey = null,
                            selectedRemoteSeasonNumber = null,
                        )
                    }
                    onConnected()
                }
                is RemoteLibraryResult.AuthError -> {
                    _localState.update {
                        it.copy(
                            isLoadingServer = false,
                            serverConnected = false,
                            serverError = res.message,
                        )
                    }
                }
                is RemoteLibraryResult.NetworkError -> {
                    _localState.update {
                        it.copy(
                            isLoadingServer = false,
                            serverConnected = false,
                            serverError = res.message,
                        )
                    }
                }
            }
        }
    }

    fun disconnectServer() {
        // Cancel in-flight refresh and stop any active remote stream (`NET-06`)
        remoteRefreshJob?.cancel()
        remoteRefreshJob = null
        lastRemoteRefreshElapsedMs = 0L
        app.playerController.stopIfRemotePlayback()
        _localState.update {
            it.copy(
                source = LibrarySource.LOCAL,
                isLoadingServer = false,
                serverConnected = false,
                serverError = null,
                remoteItems = emptyList(),
                selectedRemoteFolder = null,
                selectedRemoteSeriesKey = null,
                selectedRemoteSeasonNumber = null,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            app.remoteServerClient.disconnect()
            app.tmdbRepository.clearExternalMetadata()
            app.historyStore.removeRemoteRecords()
        }
    }

    fun setLocalFilter(filter: LocalFilter) {
        _localState.update {
            it.copy(
                localFilter = filter,
                activeTab = LibraryTab.VIDEOS,
                selectedLocalSeriesKey = null,
                selectedLocalSeasonNumber = null,
            )
        }
    }

    fun openLocalSeries(seriesKey: String) {
        _localState.update {
            it.copy(
                selectedLocalSeriesKey = seriesKey,
                selectedLocalSeasonNumber = null,
            )
        }
    }

    fun openLocalSeason(seasonNumber: Int?) {
        _localState.update { it.copy(selectedLocalSeasonNumber = seasonNumber) }
    }

    fun closeLocalSeries() {
        _localState.update {
            it.copy(
                selectedLocalSeriesKey = null,
                selectedLocalSeasonNumber = null,
            )
        }
    }

    fun setRemoteFilter(filter: RemoteFilter) {
        _localState.update {
            it.copy(
                remoteFilter = filter,
                selectedRemoteSeriesKey = null,
                selectedRemoteSeasonNumber = null,
            )
        }
    }

    fun selectRemoteFolder(folderName: String?) {
        _localState.update {
            it.copy(
                selectedRemoteFolder = folderName,
                selectedRemoteSeriesKey = null,
                selectedRemoteSeasonNumber = null,
            )
        }
    }

    fun openRemoteSeries(seriesKey: String) {
        _localState.update {
            it.copy(
                selectedRemoteSeriesKey = seriesKey,
                selectedRemoteSeasonNumber = null,
            )
        }
    }

    fun openRemoteSeason(seasonNumber: Int?) {
        _localState.update { it.copy(selectedRemoteSeasonNumber = seasonNumber) }
    }

    fun closeRemoteSeries() {
        _localState.update {
            it.copy(
                selectedRemoteSeriesKey = null,
                selectedRemoteSeasonNumber = null,
            )
        }
    }

    fun navigateBack(): Boolean {
        val current = _localState.value
        if (current.source == LibrarySource.SERVER) {
            return when {
                current.selectedRemoteSeasonNumber != null -> {
                    _localState.update { it.copy(selectedRemoteSeasonNumber = null) }
                    true
                }
                current.selectedRemoteSeriesKey != null -> {
                    _localState.update { it.copy(selectedRemoteSeriesKey = null) }
                    true
                }
                else -> false
            }
        }
        return when {
            current.selectedLocalSeasonNumber != null -> {
                _localState.update { it.copy(selectedLocalSeasonNumber = null) }
                true
            }
            current.selectedLocalSeriesKey != null -> {
                _localState.update { it.copy(selectedLocalSeriesKey = null) }
                true
            }
            else -> false
        }
    }

    fun resolveRemotePlaylist(item: RemoteMediaItem): RemotePlaylistResolution {
        val grouped = uiState.value.allGroupedRemoteEntries.ifEmpty {
            CatalogGrouper.groupRemote(_localState.value.remoteItems)
        }
        // Full cross-season series episode order (S01E01 -> S01E10 -> S02E01 ...)
        for (entry in grouped) {
            if (entry is RemoteCatalogEntry.Series) {
                val allEpisodes = entry.seasons.flatMap { season -> season.episodes.map { it.item } }
                if (allEpisodes.any { it.id == item.id }) {
                    return RemotePlaylistResolution(
                        items = allEpisodes,
                        isSeries = true,
                        folderLabel = entry.title,
                    )
                }
            }
        }
        // Movies / standalone remote videos: single item so movies never auto-chain
        return RemotePlaylistResolution(
            items = listOf(item),
            isSeries = false,
            folderLabel = item.folderName,
        )
    }

    fun getRemoteFolderPlaylist(item: RemoteMediaItem): List<RemoteMediaItem> =
        resolveRemotePlaylist(item).items

    fun selectFolder(folderPath: String?) {
        _localState.update {
            it.copy(
                selectedFolderPath = folderPath,
                activeTab = LibraryTab.VIDEOS,
                selectedLocalSeriesKey = null,
                selectedLocalSeasonNumber = null,
            )
        }
        if (folderPath != null) {
            _localState.value.videos
                .filter { it.folderPath == folderPath }
                .take(40)
                .forEach { video ->
                    app.tmdbRepository.prefetchAsync(
                        mediaKey = video.mediaKey,
                        fileNameOrTitle = video.displayName,
                        folderName = video.folderName,
                        parentFolderName = MediaTitleParser.extractParentFolderName(video.folderPath),
                    )
                }
        }
    }

    fun setTab(tab: LibraryTab) {
        _localState.update {
            it.copy(
                activeTab = tab,
                selectedLocalSeriesKey = null,
                selectedLocalSeasonNumber = null,
            )
        }
    }

    fun updateSearchQuery(query: String) {
        _localState.update {
            it.copy(
                searchQuery = query,
                selectedLocalSeriesKey = null,
                selectedLocalSeasonNumber = null,
                selectedRemoteSeriesKey = null,
                selectedRemoteSeasonNumber = null,
            )
        }
    }

    fun removeFromHistory(mediaKey: String) {
        viewModelScope.launch(Dispatchers.IO) {
            app.historyStore.removeRecord(mediaKey)
            if (mediaKey.startsWith("remote:")) {
                val remoteId = mediaKey.removePrefix("remote:")
                val duration = _localState.value.remoteItems.firstOrNull { it.id == remoteId }?.progressDurationMs ?: 0L
                app.remoteServerClient.reportProgress(remoteId, 0L, duration)
                _localState.update { state ->
                    state.copy(
                        remoteItems = state.remoteItems.map { item ->
                            if (item.id == remoteId) item.copy(progressPositionMs = 0L) else item
                        }
                    )
                }
            }
        }
    }

    fun markLocalVideoWatched(video: VideoItem) {
        viewModelScope.launch(Dispatchers.IO) {
            app.historyStore.markAsWatched(
                mediaKey = video.mediaKey,
                uriString = video.uri.toString(),
                filePath = video.filePath,
                title = app.tmdbRepository.getCached(video.mediaKey)?.playerDisplayTitle ?: video.title,
                durationMs = video.durationMs,
            )
        }
    }

    fun markRemoteItemWatched(item: RemoteMediaItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val dur = item.progressDurationMs.takeIf { it > 0L }
                ?: (item.tmdb?.runtimeMinutes?.let { it * 60_000L } ?: 60_000L)
            val baseUrl = app.remoteServerClient.config.value.baseUrl
            val uriStr = if (baseUrl.isNotBlank()) item.streamUrl(baseUrl, null) else item.mediaKey
            app.historyStore.markAsWatched(
                mediaKey = item.mediaKey,
                uriString = uriStr,
                filePath = null,
                title = item.displayTitle,
                durationMs = dur,
            )
            app.remoteServerClient.reportProgress(item.id, dur, dur)
            _localState.update { state ->
                state.copy(
                    remoteItems = state.remoteItems.map { cur ->
                        if (cur.id == item.id) cur.copy(progressPositionMs = dur, progressDurationMs = dur) else cur
                    }
                )
            }
        }
    }

    fun resetRemoteItemProgress(item: RemoteMediaItem) {
        removeFromHistory(item.mediaKey)
    }

    fun prefetchVideoMetadata(video: VideoItem, forceRefresh: Boolean = false) {
        app.tmdbRepository.prefetchAsync(
            mediaKey = video.mediaKey,
            fileNameOrTitle = video.displayName,
            folderName = video.folderName,
            forceRefresh = forceRefresh,
            parentFolderName = MediaTitleParser.extractParentFolderName(video.folderPath),
        )
    }

    fun getUserCustomTmdbKey(): String = app.tmdbRepository.getUserCustomApiKey()

    fun hasBuiltInTmdbKey(): Boolean = app.tmdbRepository.hasBuiltInApiKey()

    fun saveUserCustomTmdbKey(key: String) {
        val clean = key.trim()
        viewModelScope.launch(Dispatchers.IO) {
            val prev = app.tmdbRepository.getUserCustomApiKey()
            if (clean != prev) {
                app.tmdbRepository.setUserCustomApiKey(clean)
                launch(Dispatchers.Main.immediate) {
                    refreshLibrary()
                }
            }
        }
    }

    fun clearTmdbCache() {
        viewModelScope.launch(Dispatchers.IO) {
            app.tmdbRepository.clearCache()
            app.remoteImageCache.clear()
            launch(Dispatchers.Main.immediate) {
                refreshLibrary()
            }
        }
    }

    fun getOfficialGithubRepo(): String =
        BuildConfig.GITHUB_REPO.trim().ifBlank { DEFAULT_OFFICIAL_REPO }

    fun getBridgeDownloadUrl(): String = ZAKIEV_PLAYER_WEB_URL

    fun saveDurationFilter(enabled: Boolean, minStepIndex: Int, maxStepIndex: Int) {
        app.durationFilterStore.save(
            enabled = enabled,
            minStepIndex = minStepIndex,
            maxStepIndex = maxStepIndex,
            markOnboardingDone = true,
        )
        // Prefetch TMDB for newly revealed videos if needed
        val cfg = app.durationFilterStore.config.value
        _localState.value.videos
            .filter { cfg.matches(it.durationMs) }
            .take(40)
            .forEach { video ->
                app.tmdbRepository.prefetchAsync(
                    mediaKey = video.mediaKey,
                    fileNameOrTitle = video.displayName,
                    folderName = video.folderName,
                    parentFolderName = MediaTitleParser.extractParentFolderName(video.folderPath),
                )
            }
    }

    fun dismissDurationOnboarding() {
        val current = app.durationFilterStore.config.value
        app.durationFilterStore.save(
            enabled = current.enabled,
            minStepIndex = current.minStepIndex,
            maxStepIndex = current.maxStepIndex,
            markOnboardingDone = true,
        )
    }

    fun saveManualZoomEnabled(enabled: Boolean) {
        app.playerPreferencesStore.setManualZoomEnabled(enabled)
    }

    fun savePreferredAudioLanguage(language: AudioLanguagePreference) {
        app.playerPreferencesStore.setPreferredAudioLanguage(language)
    }

    fun saveAppLanguage(language: AppLanguage): Boolean {
        val changed = app.playerPreferencesStore.setAppLanguage(language)
        if (changed) {
            app.tmdbRepository.trimTransientCaches()
        }
        return changed
    }

    fun refreshAppLanguageFromSystem() {
        app.playerPreferencesStore.refreshAppLanguageFromSystem()
    }

    fun saveAutoPlayNextEpisode(enabled: Boolean) {
        app.playerPreferencesStore.setAutoPlayNextEpisode(enabled)
    }

    fun saveLibrarySortOrder(order: LibrarySortOrder) {
        app.playerPreferencesStore.setLibrarySortOrder(order)
    }

    companion object {
        private const val DEFAULT_OFFICIAL_REPO = "exandersfr/zakiev-player"
        private const val ZAKIEV_PLAYER_WEB_URL = "https://zakiev.fr/player/"
    }
}
