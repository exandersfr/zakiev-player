package fr.zakiev.player.ui.library

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.zakiev.player.ZakievApp
import fr.zakiev.player.data.AppUpdateInfo
import fr.zakiev.player.data.RemoteLibraryResult
import fr.zakiev.player.data.ResumePolicy
import fr.zakiev.player.data.UpdateDownloadResult
import fr.zakiev.player.model.DiscoveredServer
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.model.PlaybackRecord
import fr.zakiev.player.model.RemoteMediaItem
import fr.zakiev.player.model.ServerConnectionConfig
import fr.zakiev.player.model.VideoFolder
import fr.zakiev.player.model.VideoItem
import fr.zakiev.player.util.NaturalOrderComparator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibrarySource { LOCAL, SERVER }
enum class LibraryTab { VIDEOS, FOLDERS }
enum class RemoteFilter { ALL, MOVIES, SERIES, ONLINE, OFFLINE }

data class LibraryUiState(
    val source: LibrarySource = LibrarySource.LOCAL,
    val isScanning: Boolean = false,
    val videos: List<VideoItem> = emptyList(),
    val folders: List<VideoFolder> = emptyList(),
    val historyMap: Map<String, PlaybackRecord> = emptyMap(),
    val metadataMap: Map<String, MediaMetadata> = emptyMap(),
    val continueWatching: List<PlaybackRecord> = emptyList(),
    val selectedFolderPath: String? = null,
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
    val isDiscoveringServers: Boolean = false,
    val discoveredServers: List<DiscoveredServer> = emptyList(),
    // GitHub update state
    val updateInfo: AppUpdateInfo? = null,
    val updateBannerDismissed: Boolean = false,
    val isCheckingUpdate: Boolean = false,
    val updateDownloadProgress: Float? = null,
    val updateDownloadError: String? = null,
) {
    val filteredVideos: List<VideoItem>
        get() {
            val query = searchQuery.trim()
            val list = videos.filter { video ->
                val matchesFolder = selectedFolderPath == null || video.folderPath == selectedFolderPath
                val meta = metadataMap[video.mediaKey]
                val matchesQuery = query.isEmpty() ||
                    video.title.contains(query, ignoreCase = true) ||
                    video.folderName.contains(query, ignoreCase = true) ||
                    video.extension.contains(query, ignoreCase = true) ||
                    (meta?.title?.contains(query, ignoreCase = true) == true) ||
                    (meta?.episodeTitle?.contains(query, ignoreCase = true) == true)
                matchesFolder && matchesQuery
            }
            return if (selectedFolderPath != null) {
                list.sortedWith { a, b -> NaturalOrderComparator.compare(a.displayName, b.displayName) }
            } else {
                list
            }
        }

    val remoteFolders: List<String>
        get() = remoteItems.map { it.folderName }.distinct().sortedWith(NaturalOrderComparator)

    val filteredRemoteItems: List<RemoteMediaItem>
        get() {
            val query = searchQuery.trim()
            return remoteItems.filter { item ->
                val isEp = item.tmdb?.isEpisode == true
                val matchesFilter = when (remoteFilter) {
                    RemoteFilter.ALL -> true
                    RemoteFilter.MOVIES -> !isEp
                    RemoteFilter.SERIES -> isEp
                    RemoteFilter.ONLINE -> item.isAvailable
                    RemoteFilter.OFFLINE -> !item.isAvailable
                }
                val matchesFolder = selectedRemoteFolder == null || item.folderName == selectedRemoteFolder
                val matchesQuery = query.isEmpty() ||
                    item.title.contains(query, ignoreCase = true) ||
                    item.displayTitle.contains(query, ignoreCase = true) ||
                    item.folderName.contains(query, ignoreCase = true) ||
                    item.fileName.contains(query, ignoreCase = true)
                matchesFilter && matchesFolder && matchesQuery
            }
        }

    val remoteOnlineCount: Int
        get() = remoteItems.count { it.isAvailable }

    val remoteOfflineCount: Int
        get() = remoteItems.count { !it.isAvailable }
}

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ZakievApp

    private val _localState = MutableStateFlow(LibraryUiState())

    val uiState: StateFlow<LibraryUiState> = combine(
        _localState,
        app.historyStore.records,
        app.tmdbRepository.metadataMap,
        app.remoteServerClient.config,
    ) { local, history, metadata, serverCfg ->
        val resumable = history.values
            .filter {
                !it.mediaKey.startsWith("remote:") &&
                    (ResumePolicy.shouldResume(it.positionMs, it.durationMs) || it.positionMs > 0L)
            }
            .sortedByDescending { it.lastPlayedAt }
            .take(12)
        local.copy(
            historyMap = history,
            metadataMap = metadata,
            continueWatching = resumable,
            serverConfig = serverCfg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = LibraryUiState(),
    )

    init {
        if (app.remoteServerClient.config.value.isConfigured) {
            refreshRemoteLibrary()
        }
        checkForAppUpdate(silent = true)
    }

    fun setSource(source: LibrarySource) {
        _localState.update { it.copy(source = source) }
        if (source == LibrarySource.SERVER && app.remoteServerClient.config.value.isConfigured) {
            refreshRemoteLibrary()
        }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            _localState.update { it.copy(isScanning = true) }
            val result = app.videoScanner.scan()
            _localState.update {
                it.copy(
                    isScanning = false,
                    videos = result.videos,
                    folders = result.folders,
                )
            }
            result.videos.take(25).forEach { video ->
                app.tmdbRepository.prefetchAsync(
                    mediaKey = video.mediaKey,
                    fileNameOrTitle = video.displayName,
                    folderName = video.folderName,
                )
            }
        }
        if (app.remoteServerClient.config.value.isConfigured) {
            refreshRemoteLibrary()
        }
    }

    fun refreshRemoteLibrary() {
        viewModelScope.launch {
            _localState.update { it.copy(isLoadingServer = true, serverError = null) }
            when (val res = app.remoteServerClient.fetchLibrary()) {
                is RemoteLibraryResult.Success -> {
                    app.tmdbRepository.putExternalMetadata(res.items.mapNotNull { it.tmdb })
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
                        serverError = "Adresse invalide. Utilise une IP locale (ex. 192.168.1.42:8765) ou HTTPS.",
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
                        serverError = "Impossible de joindre Zakiev Bridge à $normalized",
                    )
                }
                return@launch
            }

            when (val res = app.remoteServerClient.fetchLibrary(normalized, pin)) {
                is RemoteLibraryResult.Success -> {
                    app.tmdbRepository.putExternalMetadata(res.items.mapNotNull { it.tmdb })
                    _localState.update {
                        it.copy(
                            source = LibrarySource.SERVER,
                            isLoadingServer = false,
                            serverConnected = true,
                            serverError = null,
                            remoteItems = res.items,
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
        app.remoteServerClient.disconnect()
        app.historyStore.removeRemoteRecords()
        _localState.update {
            it.copy(
                source = LibrarySource.LOCAL,
                serverConnected = false,
                serverError = null,
                remoteItems = emptyList(),
                selectedRemoteFolder = null,
            )
        }
    }

    fun setRemoteFilter(filter: RemoteFilter) {
        _localState.update { it.copy(remoteFilter = filter) }
    }

    fun selectRemoteFolder(folderName: String?) {
        _localState.update { it.copy(selectedRemoteFolder = folderName) }
    }

    fun getRemoteFolderPlaylist(item: RemoteMediaItem): List<RemoteMediaItem> {
        val all = _localState.value.remoteItems
        val sameFolder = all
            .filter { it.folderId == item.folderId && it.folderId.isNotBlank() }
            .ifEmpty { all.filter { it.folderName == item.folderName } }
            .sortedWith { a, b -> NaturalOrderComparator.compare(a.fileName, b.fileName) }
        return sameFolder.ifEmpty { listOf(item) }
    }

    fun selectFolder(folderPath: String?) {
        _localState.update {
            it.copy(
                selectedFolderPath = folderPath,
                activeTab = LibraryTab.VIDEOS,
            )
        }
        if (folderPath != null) {
            _localState.value.videos
                .filter { it.folderPath == folderPath }
                .take(30)
                .forEach { video ->
                    app.tmdbRepository.prefetchAsync(
                        mediaKey = video.mediaKey,
                        fileNameOrTitle = video.displayName,
                        folderName = video.folderName,
                    )
                }
        }
    }

    fun setTab(tab: LibraryTab) {
        _localState.update { it.copy(activeTab = tab) }
    }

    fun updateSearchQuery(query: String) {
        _localState.update { it.copy(searchQuery = query) }
    }

    fun removeFromHistory(mediaKey: String) {
        app.historyStore.removeRecord(mediaKey)
    }

    fun prefetchVideoMetadata(video: VideoItem, forceRefresh: Boolean = false) {
        app.tmdbRepository.prefetchAsync(
            mediaKey = video.mediaKey,
            fileNameOrTitle = video.displayName,
            folderName = video.folderName,
            forceRefresh = forceRefresh,
        )
    }

    fun getUserCustomTmdbKey(): String = app.tmdbRepository.getUserCustomApiKey()

    fun hasBuiltInTmdbKey(): Boolean = app.tmdbRepository.hasBuiltInApiKey()

    fun saveUserCustomTmdbKey(key: String) {
        app.tmdbRepository.setUserCustomApiKey(key)
        refreshLibrary()
    }

    fun clearTmdbCache() {
        app.tmdbRepository.clearCache()
        app.remoteImageCache.clear()
        refreshLibrary()
    }

    fun getOfficialGithubRepo(): String = app.updateChecker.getOfficialRepo()

    fun getOfficialReleasesUrl(): String = app.updateChecker.getReleasesPageUrl()

    fun checkForAppUpdate(silent: Boolean = false) {
        viewModelScope.launch {
            _localState.update { it.copy(isCheckingUpdate = true, updateDownloadError = null) }
            val info = app.updateChecker.checkForUpdate()
            _localState.update {
                it.copy(
                    isCheckingUpdate = false,
                    updateInfo = if (silent && !info.hasUpdate) it.updateInfo else info,
                    updateBannerDismissed = if (info.hasUpdate) false else it.updateBannerDismissed,
                )
            }
        }
    }

    fun dismissUpdateBanner() {
        _localState.update { it.copy(updateBannerDismissed = true) }
    }

    fun downloadAndInstallUpdate() {
        val info = _localState.value.updateInfo ?: return
        viewModelScope.launch {
            _localState.update { it.copy(updateDownloadProgress = 0.02f, updateDownloadError = null) }
            when (
                val res = app.updateChecker.downloadAndVerifyApk(info) { progress ->
                    _localState.update { it.copy(updateDownloadProgress = progress) }
                }
            ) {
                is UpdateDownloadResult.Ready -> {
                    _localState.update { it.copy(updateDownloadProgress = null, updateDownloadError = null) }
                    runCatching { app.updateChecker.launchApkInstaller(res.apkFile) }
                }
                is UpdateDownloadResult.Failed -> {
                    _localState.update {
                        it.copy(
                            updateDownloadProgress = null,
                            updateDownloadError = res.reason,
                        )
                    }
                }
            }
        }
    }
}
