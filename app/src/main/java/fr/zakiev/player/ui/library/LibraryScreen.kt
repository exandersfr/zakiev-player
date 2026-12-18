package fr.zakiev.player.ui.library

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.UsbOff
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.zakiev.player.data.AppUpdateInfo
import fr.zakiev.player.data.RemoteImageCache
import fr.zakiev.player.data.ResumePolicy
import fr.zakiev.player.data.VideoThumbnailCache
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.model.PlaybackRecord
import fr.zakiev.player.model.PlayerUiState
import fr.zakiev.player.model.RemoteMediaItem
import fr.zakiev.player.model.VideoFolder
import fr.zakiev.player.model.VideoItem
import fr.zakiev.player.ui.components.RemoteBitmapImage
import fr.zakiev.player.ui.components.SmartMediaImage
import fr.zakiev.player.ui.theme.ZakievColors
import fr.zakiev.player.util.TimeFormatter

@Composable
fun LibraryScreen(
    uiState: LibraryUiState,
    playerState: PlayerUiState,
    thumbnailCache: VideoThumbnailCache,
    remoteImageCache: RemoteImageCache,
    customTmdbApiKey: String,
    hasBuiltInTmdbKey: Boolean,
    officialGithubRepo: String,
    officialReleasesUrl: String,
    hasStoragePermission: Boolean,
    isPartialAccess: Boolean,
    onRequestPermission: () -> Unit,
    onPickFile: () -> Unit,
    onRefresh: () -> Unit,
    onSetSource: (LibrarySource) -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    onOpenRemoteVideo: (RemoteMediaItem) -> Unit,
    onOpenRecord: (PlaybackRecord) -> Unit,
    onRemoveRecord: (String) -> Unit,
    onSelectFolder: (String?) -> Unit,
    onSelectTab: (LibraryTab) -> Unit,
    onSetRemoteFilter: (RemoteFilter) -> Unit,
    onSelectRemoteFolder: (String?) -> Unit,
    onSearchChange: (String) -> Unit,
    onPrefetchVideoMeta: (VideoItem, Boolean) -> Unit,
    onDiscoverServers: () -> Unit,
    onConnectServer: (url: String, pin: String, onSuccess: () -> Unit) -> Unit,
    onDisconnectServer: () -> Unit,
    onSaveCustomTmdbKey: (tmdbKey: String) -> Unit,
    onClearTmdbCache: () -> Unit,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    onDismissUpdateBanner: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onResumeActivePlayer: () -> Unit,
    onToggleMiniPlayPause: () -> Unit,
    onCloseMiniPlayer: () -> Unit,
) {
    var showSearch by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    var inspectedVideo by remember { mutableStateOf<VideoItem?>(null) }
    var inspectedRemoteItem by remember { mutableStateOf<RemoteMediaItem?>(null) }

    Scaffold(
        containerColor = ZakievColors.Background,
        topBar = {
            LibraryTopBar(
                showSearch = showSearch,
                searchQuery = uiState.searchQuery,
                isServerConnected = uiState.serverConnected,
                onToggleSearch = {
                    showSearch = !showSearch
                    if (!showSearch) onSearchChange("")
                },
                onSearchChange = onSearchChange,
                onOpenServerDialog = { showServerDialog = true },
                onPickFile = onPickFile,
                onRefresh = onRefresh,
                onOpenSettings = { showSettingsDialog = true },
            )
        },
        bottomBar = {
            AnimatedVisibility(visible = playerState.hasMedia) {
                MiniPlayerBar(
                    playerState = playerState,
                    metadata = uiState.metadataMap[playerState.mediaKey],
                    thumbnailCache = thumbnailCache,
                    remoteImageCache = remoteImageCache,
                    onClick = onResumeActivePlayer,
                    onTogglePlayPause = onToggleMiniPlayPause,
                    onClose = onCloseMiniPlayer,
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // GitHub Auto-Update Banner
            val update = uiState.updateInfo
            if (update != null && update.hasUpdate && !uiState.updateBannerDismissed) {
                UpdateAvailableBanner(
                    update = update,
                    downloadProgress = uiState.updateDownloadProgress,
                    onInstall = onInstallUpdate,
                    onDismiss = onDismissUpdateBanner,
                )
            }

            // Source selector bar: Téléphone | PC (Bridge)
            SourceSwitchRow(
                activeSource = uiState.source,
                serverConfigured = uiState.serverConfig.isConfigured,
                serverConnected = uiState.serverConnected,
                serverName = uiState.serverConfig.serverName,
                remoteCount = uiState.remoteItems.size,
                onSelectLocal = { onSetSource(LibrarySource.LOCAL) },
                onSelectServer = { onSetSource(LibrarySource.SERVER) },
            )

            if (uiState.source == LibrarySource.SERVER) {
                RemoteServerLibraryContent(
                    uiState = uiState,
                    remoteImageCache = remoteImageCache,
                    releasesUrl = officialReleasesUrl,
                    onOpenServerSettings = { showServerDialog = true },
                    onRefreshServer = onRefresh,
                    onSetFilter = onSetRemoteFilter,
                    onSelectFolder = onSelectRemoteFolder,
                    onClickItem = { item ->
                        if (item.isAvailable) {
                            onOpenRemoteVideo(item)
                        } else {
                            inspectedRemoteItem = item
                        }
                    },
                    onInfoClick = { inspectedRemoteItem = it },
                    onOpenExternalUrl = onOpenExternalUrl,
                    onOpenAbout = { showAboutDialog = true },
                )
            } else {
                LocalLibraryContent(
                    uiState = uiState,
                    thumbnailCache = thumbnailCache,
                    remoteImageCache = remoteImageCache,
                    hasStoragePermission = hasStoragePermission,
                    isPartialAccess = isPartialAccess,
                    onRequestPermission = onRequestPermission,
                    onPickFile = onPickFile,
                    onSelectTab = onSelectTab,
                    onSelectFolder = onSelectFolder,
                    onOpenVideo = onOpenVideo,
                    onOpenRecord = onOpenRecord,
                    onRemoveRecord = onRemoveRecord,
                    onPrefetchVideoMeta = onPrefetchVideoMeta,
                    onInspectVideo = {
                        onPrefetchVideoMeta(it, false)
                        inspectedVideo = it
                    },
                    onOpenExternalUrl = onOpenExternalUrl,
                    onOpenAbout = { showAboutDialog = true },
                )
            }
        }
    }

    // Local Video TMDB sheet
    inspectedVideo?.let { video ->
        VideoDetailsModalSheet(
            video = video,
            metadata = uiState.metadataMap[video.mediaKey],
            record = uiState.historyMap[video.mediaKey],
            remoteImageCache = remoteImageCache,
            thumbnailCache = thumbnailCache,
            onDismiss = { inspectedVideo = null },
            onPlay = {
                inspectedVideo = null
                onOpenVideo(video)
            },
            onRefreshTmdb = { onPrefetchVideoMeta(video, true) },
        )
    }

    // Remote PC Video TMDB + Offline sheet
    inspectedRemoteItem?.let { remoteItem ->
        RemoteVideoDetailsModalSheet(
            item = remoteItem,
            localRecord = uiState.historyMap[remoteItem.mediaKey],
            remoteImageCache = remoteImageCache,
            onDismiss = { inspectedRemoteItem = null },
            onPlay = {
                inspectedRemoteItem = null
                onOpenRemoteVideo(remoteItem)
            },
        )
    }

    // Zakiev Bridge Connection Dialog
    if (showServerDialog) {
        ServerConnectionDialog(
            config = uiState.serverConfig,
            releasesUrl = officialReleasesUrl,
            isConnecting = uiState.isLoadingServer,
            isDiscovering = uiState.isDiscoveringServers,
            discoveredServers = uiState.discoveredServers,
            errorMessage = uiState.serverError,
            onDiscover = onDiscoverServers,
            onConnect = { url, pin ->
                onConnectServer(url, pin) { showServerDialog = false }
            },
            onDisconnect = {
                onDisconnectServer()
                showServerDialog = false
            },
            onOpenUrl = onOpenExternalUrl,
            onDismiss = { showServerDialog = false },
        )
    }

    // Settings Dialog (TMDB + GitHub Updates + About)
    if (showSettingsDialog) {
        AppSettingsDialog(
            customTmdbKey = customTmdbApiKey,
            hasBuiltInTmdbKey = hasBuiltInTmdbKey,
            cachedTmdbCount = uiState.metadataMap.size,
            officialGithubRepo = officialGithubRepo,
            updateInfo = uiState.updateInfo,
            isCheckingUpdate = uiState.isCheckingUpdate,
            updateDownloadProgress = uiState.updateDownloadProgress,
            updateDownloadError = uiState.updateDownloadError,
            onDismiss = { showSettingsDialog = false },
            onSaveCustomTmdbKey = { key ->
                onSaveCustomTmdbKey(key)
                showSettingsDialog = false
            },
            onClearTmdbCache = {
                onClearTmdbCache()
                showSettingsDialog = false
            },
            onCheckUpdate = onCheckUpdate,
            onInstallUpdate = onInstallUpdate,
            onOpenAbout = {
                showSettingsDialog = false
                showAboutDialog = true
            },
            onOpenUrl = onOpenExternalUrl,
        )
    }

    if (showAboutDialog) {
        AboutAndLicensesDialog(
            officialGithubRepo = officialGithubRepo,
            onOpenUrl = onOpenExternalUrl,
            onDismiss = { showAboutDialog = false },
        )
    }
}

@Composable
private fun UpdateAvailableBanner(
    update: AppUpdateInfo,
    downloadProgress: Float?,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = Color(0x29FF0033),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .border(1.dp, Color(0x66FF0033), RoundedCornerShape(12.dp)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = ZakievColors.Accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Mise à jour ${update.latestVersion} disponible",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (downloadProgress == null && update.apkDownloadUrl != null) {
                    Text(
                        text = "Installer",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(ZakievColors.Accent)
                            .clickable(onClick = onInstall)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Fermer",
                    tint = ZakievColors.TextSecondary,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable(onClick = onDismiss),
                )
            }
            if (downloadProgress != null) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { downloadProgress },
                    color = ZakievColors.Accent,
                    trackColor = Color(0x33FFFFFF),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SourceSwitchRow(
    activeSource: LibrarySource,
    serverConfigured: Boolean,
    serverConnected: Boolean,
    serverName: String,
    remoteCount: Int,
    onSelectLocal: () -> Unit,
    onSelectServer: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val localSelected = activeSource == LibrarySource.LOCAL
        Surface(
            color = if (localSelected) ZakievColors.SurfaceElevated else ZakievColors.Surface,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .border(
                    1.dp,
                    if (localSelected) ZakievColors.Accent else ZakievColors.Divider,
                    RoundedCornerShape(12.dp),
                )
                .clickable(onClick = onSelectLocal),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhoneAndroid,
                    contentDescription = null,
                    tint = if (localSelected) ZakievColors.Accent else ZakievColors.TextSecondary,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Téléphone",
                    color = if (localSelected) Color.White else ZakievColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        val serverSelected = activeSource == LibrarySource.SERVER
        Surface(
            color = if (serverSelected) ZakievColors.SurfaceElevated else ZakievColors.Surface,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .border(
                    1.dp,
                    if (serverSelected) ZakievColors.Accent else ZakievColors.Divider,
                    RoundedCornerShape(12.dp),
                )
                .clickable(onClick = onSelectServer),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                serverConnected -> Color(0xFF22C55E)
                                serverConfigured -> Color(0xFFF59E0B)
                                else -> ZakievColors.TextMuted
                            }
                        )
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = when {
                        serverConnected && remoteCount > 0 -> "PC Bridge ($remoteCount)"
                        serverName.isNotBlank() -> serverName
                        else -> "PC (Bridge)"
                    },
                    color = if (serverSelected) Color.White else ZakievColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun RemoteServerLibraryContent(
    uiState: LibraryUiState,
    remoteImageCache: RemoteImageCache,
    releasesUrl: String,
    onOpenServerSettings: () -> Unit,
    onRefreshServer: () -> Unit,
    onSetFilter: (RemoteFilter) -> Unit,
    onSelectFolder: (String?) -> Unit,
    onClickItem: (RemoteMediaItem) -> Unit,
    onInfoClick: (RemoteMediaItem) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenAbout: () -> Unit,
) {
    if (!uiState.serverConfig.isConfigured) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Surface(
                color = ZakievColors.Surface,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ZakievColors.Divider, RoundedCornerShape(18.dp)),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ZakievBrandBadge(isBridge = true, size = 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Connecte ton PC avec Zakiev Bridge",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Regarde tes films et séries PC sur ton téléphone en Wi-Fi, sans rien copier.",
                                color = ZakievColors.TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    BridgeOnboardingStep(
                        step = "1",
                        title = "Télécharge Zakiev Bridge sur ton PC Windows",
                        subtitle = "Le logiciel compagnon gratuit s'appelle Zakiev Bridge (disponible sur GitHub Releases).",
                    )
                    Spacer(Modifier.height(10.dp))
                    BridgeOnboardingStep(
                        step = "2",
                        title = "Glisse-dépose tes films ou dossiers",
                        subtitle = "Aucune copie sur ton disque : Zakiev Bridge relie tes fichiers et récupère automatiquement les infos TMDB.",
                    )
                    Spacer(Modifier.height(10.dp))
                    BridgeOnboardingStep(
                        step = "3",
                        title = "Connecte ton téléphone avec le code PIN",
                        subtitle = "Sur le même Wi-Fi, Zakiev Player détecte ton PC et demande le code PIN affiché sur Zakiev Bridge.",
                    )

                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = onOpenServerSettings,
                        colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Computer, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Connecter mon PC", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onOpenExternalUrl(releasesUrl) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            tint = ZakievColors.BridgeGreen,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Télécharger Zakiev Bridge (GitHub)", color = ZakievColors.TextPrimary)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            ProjectAttributionFooter(
                onOpenUrl = onOpenExternalUrl,
                onOpenAbout = onOpenAbout,
            )
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Status strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ZakievColors.Surface)
                .clickable(onClick = onOpenServerSettings)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Computer,
                contentDescription = null,
                tint = if (uiState.serverConnected) Color(0xFF22C55E) else Color(0xFFF59E0B),
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = uiState.serverConfig.serverName.ifBlank { uiState.serverConfig.baseUrl },
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val statusDetail = when {
                    uiState.isLoadingServer -> "Synchronisation..."
                    uiState.serverError != null -> uiState.serverError
                    else -> "${uiState.remoteOnlineCount} en ligne • ${uiState.remoteOfflineCount} hors ligne"
                }
                Text(
                    text = statusDetail,
                    color = if (uiState.serverError != null) Color(0xFFFF6B78) else ZakievColors.TextSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 2,
                )
            }
            Text(
                text = "Configurer",
                color = ZakievColors.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        // Filter & Folder chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("rf_all") {
                FilterChip(
                    selected = uiState.remoteFilter == RemoteFilter.ALL && uiState.selectedRemoteFolder == null,
                    onClick = {
                        onSetFilter(RemoteFilter.ALL)
                        onSelectFolder(null)
                    },
                    label = { Text("Tout (${uiState.remoteItems.size})") },
                    colors = chipColors(),
                )
            }
            item("rf_movies") {
                FilterChip(
                    selected = uiState.remoteFilter == RemoteFilter.MOVIES,
                    onClick = { onSetFilter(RemoteFilter.MOVIES) },
                    label = { Text("Films") },
                    colors = chipColors(),
                )
            }
            item("rf_series") {
                FilterChip(
                    selected = uiState.remoteFilter == RemoteFilter.SERIES,
                    onClick = { onSetFilter(RemoteFilter.SERIES) },
                    label = { Text("Séries") },
                    colors = chipColors(),
                )
            }
            item("rf_online") {
                FilterChip(
                    selected = uiState.remoteFilter == RemoteFilter.ONLINE,
                    onClick = { onSetFilter(RemoteFilter.ONLINE) },
                    label = { Text("En ligne (${uiState.remoteOnlineCount})") },
                    colors = chipColors(),
                )
            }
            if (uiState.remoteOfflineCount > 0) {
                item("rf_offline") {
                    FilterChip(
                        selected = uiState.remoteFilter == RemoteFilter.OFFLINE,
                        onClick = { onSetFilter(RemoteFilter.OFFLINE) },
                        label = { Text("Hors ligne (${uiState.remoteOfflineCount})") },
                        colors = chipColors(),
                    )
                }
            }
            items(uiState.remoteFolders, key = { "rfolder_$it" }) { folder ->
                FilterChip(
                    selected = uiState.selectedRemoteFolder == folder,
                    onClick = {
                        onSelectFolder(if (uiState.selectedRemoteFolder == folder) null else folder)
                    },
                    label = { Text(folder) },
                    colors = chipColors(),
                )
            }
        }

        if (uiState.isLoadingServer && uiState.remoteItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ZakievColors.Accent)
            }
        } else if (uiState.filteredRemoteItems.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp, vertical = 56.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Computer,
                    contentDescription = null,
                    tint = ZakievColors.TextMuted,
                    modifier = Modifier.size(52.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (uiState.serverError != null) "Zakiev Bridge hors ligne" else "Aucune vidéo dans Zakiev Bridge",
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = uiState.serverError
                        ?: "Glisse-dépose tes films ou dossiers dans Zakiev Bridge sur ton PC.",
                    color = ZakievColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onRefreshServer,
                        colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                    ) {
                        Text("Réessayer")
                    }
                    OutlinedButton(onClick = onOpenServerSettings) {
                        Text("Configurer", color = Color.White)
                    }
                }
                Spacer(Modifier.height(18.dp))
                ProjectAttributionFooter(
                    onOpenUrl = onOpenExternalUrl,
                    onOpenAbout = onOpenAbout,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(uiState.filteredRemoteItems, key = { it.mediaKey }) { item ->
                    RemoteVideoRow(
                        item = item,
                        localRecord = uiState.historyMap[item.mediaKey],
                        remoteImageCache = remoteImageCache,
                        onClick = { onClickItem(item) },
                        onInfoClick = { onInfoClick(item) },
                    )
                }
                item(key = "remote_attribution_footer") {
                    ProjectAttributionFooter(
                        onOpenUrl = onOpenExternalUrl,
                        onOpenAbout = onOpenAbout,
                    )
                }
            }
        }
    }
}

@Composable
private fun BridgeOnboardingStep(
    step: String,
    title: String,
    subtitle: String,
) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(ZakievColors.SurfaceElevated)
                .border(1.dp, ZakievColors.BridgeGreen.copy(alpha = 0.6f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(step, color = ZakievColors.BridgeGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = ZakievColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun RemoteVideoRow(
    item: RemoteMediaItem,
    localRecord: PlaybackRecord?,
    remoteImageCache: RemoteImageCache,
    onClick: () -> Unit,
    onInfoClick: () -> Unit,
) {
    val meta = item.tmdb
    val progressFrac = localRecord?.progressFraction?.takeIf { it > 0.01f } ?: item.progressFraction

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (item.isAvailable) 1f else 0.72f)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(136.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(ZakievColors.SurfaceElevated),
        ) {
            RemoteBitmapImage(
                url = meta?.preferredCardImageUrl,
                remoteImageCache = remoteImageCache,
                modifier = Modifier.fillMaxSize(),
            )

            if (!item.isAvailable) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xE6D97706))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.UsbOff,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(11.dp),
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = "Hors ligne",
                        color = Color.White,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                Text(
                    text = item.extension,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xB8000000))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }

            if (progressFrac > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color(0x44FFFFFF)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressFrac)
                            .height(3.dp)
                            .background(ZakievColors.Accent),
                    )
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.displayTitle,
                color = ZakievColors.TextPrimary,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            val metaParts = buildList {
                meta?.year?.let { add(it) }
                meta?.formattedRating?.let { add("★ $it") }
                add(item.folderName)
                if (item.sizeBytes > 0L) add(TimeFormatter.formatFileSize(item.sizeBytes))
            }
            Text(
                text = metaParts.joinToString(" • "),
                color = ZakievColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!item.isAvailable) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${item.driveLabel ?: "Disque externe"} débranché sur le PC",
                    color = Color(0xFFFBBF24),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }

        IconButton(onClick = onInfoClick) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = "Fiche TMDB",
                tint = if (meta != null) ZakievColors.TextSecondary else ZakievColors.TextMuted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun LocalLibraryContent(
    uiState: LibraryUiState,
    thumbnailCache: VideoThumbnailCache,
    remoteImageCache: RemoteImageCache,
    hasStoragePermission: Boolean,
    isPartialAccess: Boolean,
    onRequestPermission: () -> Unit,
    onPickFile: () -> Unit,
    onSelectTab: (LibraryTab) -> Unit,
    onSelectFolder: (String?) -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    onOpenRecord: (PlaybackRecord) -> Unit,
    onRemoveRecord: (String) -> Unit,
    onPrefetchVideoMeta: (VideoItem, Boolean) -> Unit,
    onInspectVideo: (VideoItem) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenAbout: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (!hasStoragePermission) {
            PermissionCard(
                onGrantClick = onRequestPermission,
                onPickFileClick = onPickFile,
            )
        } else if (isPartialAccess) {
            PartialAccessBanner(onGrantFullClick = onRequestPermission)
        }

        TabAndFolderHeader(
            activeTab = uiState.activeTab,
            folders = uiState.folders,
            selectedFolderPath = uiState.selectedFolderPath,
            totalVideos = uiState.videos.size,
            onSelectTab = onSelectTab,
            onSelectFolder = onSelectFolder,
        )

        if (uiState.isScanning && uiState.videos.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = ZakievColors.Accent)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Analyse des vidéos locales...",
                        color = ZakievColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        } else if (uiState.activeTab == LibraryTab.FOLDERS) {
            FolderGrid(
                folders = uiState.folders,
                metadataMap = uiState.metadataMap,
                thumbnailCache = thumbnailCache,
                remoteImageCache = remoteImageCache,
                onOpenFolder = { onSelectFolder(it.path) },
                onPickFile = onPickFile,
                onOpenExternalUrl = onOpenExternalUrl,
                onOpenAbout = onOpenAbout,
            )
        } else {
            val filtered = uiState.filteredVideos
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                if (uiState.continueWatching.isNotEmpty() &&
                    uiState.selectedFolderPath == null &&
                    uiState.searchQuery.isBlank()
                ) {
                    item(key = "continue_watching_section") {
                        ContinueWatchingSection(
                            records = uiState.continueWatching,
                            metadataMap = uiState.metadataMap,
                            thumbnailCache = thumbnailCache,
                            remoteImageCache = remoteImageCache,
                            onOpenRecord = onOpenRecord,
                            onRemoveRecord = onRemoveRecord,
                        )
                    }
                }

                if (filtered.isEmpty()) {
                    item(key = "empty_videos") {
                        EmptyVideosState(
                            hasPermission = hasStoragePermission,
                            hasSearch = uiState.searchQuery.isNotBlank(),
                            onPickFile = onPickFile,
                        )
                    }
                } else {
                    item(key = "videos_section_title") {
                        val title = uiState.selectedFolderPath?.let { path ->
                            uiState.folders.firstOrNull { it.path == path }?.name ?: "Dossier"
                        } ?: "Toutes les vidéos"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = title,
                                color = ZakievColors.TextPrimary,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "${filtered.size} fichier${if (filtered.size > 1) "s" else ""}",
                                color = ZakievColors.TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }

                    items(filtered, key = { it.id }) { video ->
                        val record = uiState.historyMap[video.mediaKey]
                        val meta = uiState.metadataMap[video.mediaKey]
                        LaunchedEffect(video.mediaKey) {
                            if (meta == null) {
                                onPrefetchVideoMeta(video, false)
                            }
                        }
                        VideoListRow(
                            video = video,
                            record = record,
                            metadata = meta,
                            thumbnailCache = thumbnailCache,
                            remoteImageCache = remoteImageCache,
                            onClick = { onOpenVideo(video) },
                            onInfoClick = { onInspectVideo(video) },
                        )
                    }
                }

                item(key = "local_attribution_footer") {
                    ProjectAttributionFooter(
                        onOpenUrl = onOpenExternalUrl,
                        onOpenAbout = onOpenAbout,
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryTopBar(
    showSearch: Boolean,
    searchQuery: String,
    isServerConnected: Boolean,
    onToggleSearch: () -> Unit,
    onSearchChange: (String) -> Unit,
    onOpenServerDialog: () -> Unit,
    onPickFile: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ZakievColors.Background)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ZakievBrandBadge(isBridge = false, size = 34.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Zakiev Player",
                color = ZakievColors.TextPrimary,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onOpenServerDialog) {
                Box {
                    Icon(
                        imageVector = Icons.Rounded.Computer,
                        contentDescription = "Zakiev Bridge",
                        tint = if (isServerConnected) ZakievColors.BridgeGreen else ZakievColors.TextPrimary,
                    )
                }
            }
            IconButton(onClick = onToggleSearch) {
                Icon(
                    imageVector = if (showSearch) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = "Rechercher",
                    tint = ZakievColors.TextPrimary,
                )
            }
            IconButton(onClick = onRefresh) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Actualiser",
                    tint = ZakievColors.TextPrimary,
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = "Paramètres",
                    tint = ZakievColors.TextPrimary,
                )
            }
            Surface(
                color = ZakievColors.SurfaceElevated,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onPickFile),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = ZakievColors.Accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "Ouvrir",
                        color = ZakievColors.TextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
        }

        AnimatedVisibility(visible = showSearch) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Rechercher un film, série, dossier...", color = ZakievColors.TextMuted) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ZakievColors.Accent,
                    unfocusedBorderColor = ZakievColors.Divider,
                    focusedContainerColor = ZakievColors.Surface,
                    unfocusedContainerColor = ZakievColors.Surface,
                    focusedTextColor = ZakievColors.TextPrimary,
                    unfocusedTextColor = ZakievColors.TextPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
            )
        }
    }
}

@Composable
private fun TabAndFolderHeader(
    activeTab: LibraryTab,
    folders: List<VideoFolder>,
    selectedFolderPath: String?,
    totalVideos: Int,
    onSelectTab: (LibraryTab) -> Unit,
    onSelectFolder: (String?) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "tab_videos") {
            FilterChip(
                selected = activeTab == LibraryTab.VIDEOS && selectedFolderPath == null,
                onClick = {
                    onSelectTab(LibraryTab.VIDEOS)
                    onSelectFolder(null)
                },
                label = { Text("Toutes ($totalVideos)") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.VideoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                colors = chipColors(),
            )
        }
        item(key = "tab_folders") {
            FilterChip(
                selected = activeTab == LibraryTab.FOLDERS,
                onClick = { onSelectTab(LibraryTab.FOLDERS) },
                label = { Text("Dossiers (${folders.size})") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                colors = chipColors(),
            )
        }
        items(folders, key = { it.path }) { folder ->
            FilterChip(
                selected = activeTab == LibraryTab.VIDEOS && selectedFolderPath == folder.path,
                onClick = { onSelectFolder(folder.path) },
                label = { Text("${folder.name} (${folder.videoCount})") },
                colors = chipColors(),
            )
        }
    }
}

@Composable
private fun chipColors() = FilterChipDefaults.filterChipColors(
    containerColor = ZakievColors.Surface,
    labelColor = ZakievColors.TextSecondary,
    iconColor = ZakievColors.TextSecondary,
    selectedContainerColor = ZakievColors.Accent,
    selectedLabelColor = Color.White,
    selectedLeadingIconColor = Color.White,
)

@Composable
private fun ContinueWatchingSection(
    records: List<PlaybackRecord>,
    metadataMap: Map<String, MediaMetadata>,
    thumbnailCache: VideoThumbnailCache,
    remoteImageCache: RemoteImageCache,
    onOpenRecord: (PlaybackRecord) -> Unit,
    onRemoveRecord: (String) -> Unit,
) {
    Column(modifier = Modifier.padding(top = 8.dp, bottom = 10.dp)) {
        Text(
            text = "Reprendre la lecture",
            color = ZakievColors.TextPrimary,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(records, key = { it.mediaKey }) { record ->
                ContinueWatchingCard(
                    record = record,
                    metadata = metadataMap[record.mediaKey],
                    thumbnailCache = thumbnailCache,
                    remoteImageCache = remoteImageCache,
                    onClick = { onOpenRecord(record) },
                    onRemove = { onRemoveRecord(record.mediaKey) },
                )
            }
        }
    }
}

@Composable
private fun ContinueWatchingCard(
    record: PlaybackRecord,
    metadata: MediaMetadata?,
    thumbnailCache: VideoThumbnailCache,
    remoteImageCache: RemoteImageCache,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val uri = remember(record.uriString) { runCatching { Uri.parse(record.uriString) }.getOrNull() }
    Column(
        modifier = Modifier
            .width(196.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ZakievColors.Surface)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(ZakievColors.SurfaceElevated),
        ) {
            SmartMediaImage(
                remoteUrl = metadata?.preferredCardImageUrl,
                localCacheKey = record.mediaKey,
                localUri = uri,
                localFilePath = record.filePath,
                durationMs = record.durationMs,
                remoteImageCache = remoteImageCache,
                thumbnailCache = thumbnailCache,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000))))
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000))
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Retirer",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }
            val pillText = if (record.durationMs > 0L) {
                "Reste ${TimeFormatter.formatDuration(record.remainingMs)}"
            } else {
                TimeFormatter.formatDuration(record.positionMs)
            }
            Text(
                text = pillText,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 8.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xB8000000))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color(0x55FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(record.progressFraction)
                        .height(3.dp)
                        .background(ZakievColors.Accent),
                )
            }
        }
        Text(
            text = metadata?.playerDisplayTitle ?: record.title,
            color = ZakievColors.TextPrimary,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun VideoListRow(
    video: VideoItem,
    record: PlaybackRecord?,
    metadata: MediaMetadata?,
    thumbnailCache: VideoThumbnailCache,
    remoteImageCache: RemoteImageCache,
    onClick: () -> Unit,
    onInfoClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(136.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(ZakievColors.SurfaceElevated),
        ) {
            SmartMediaImage(
                remoteUrl = metadata?.preferredCardImageUrl,
                localCacheKey = video.mediaKey,
                localUri = video.uri,
                localFilePath = video.filePath,
                durationMs = video.durationMs,
                remoteImageCache = remoteImageCache,
                thumbnailCache = thumbnailCache,
                modifier = Modifier.fillMaxSize(),
            )
            Text(
                text = video.extension,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0xB8000000))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
            if (video.durationMs > 0L) {
                Text(
                    text = TimeFormatter.formatDuration(video.durationMs),
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xCC000000))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            if (record != null && record.progressFraction > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color(0x44FFFFFF)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(record.progressFraction)
                            .height(3.dp)
                            .background(ZakievColors.Accent),
                    )
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = metadata?.playerDisplayTitle ?: video.title,
                color = ZakievColors.TextPrimary,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            val metaParts = buildList {
                metadata?.year?.let { add(it) }
                metadata?.formattedRating?.let { add("★ $it") }
                video.resolutionLabel?.let { add(it) }
                add(TimeFormatter.formatFileSize(video.sizeBytes))
            }
            Text(
                text = metaParts.joinToString(" • "),
                color = ZakievColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (record != null && ResumePolicy.shouldResume(record.positionMs, record.durationMs)) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "Reprise à ${TimeFormatter.formatDuration(record.positionMs)}",
                    color = ZakievColors.Accent,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }

        IconButton(onClick = onInfoClick) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = "Fiche TMDB",
                tint = if (metadata != null) ZakievColors.TextSecondary else ZakievColors.TextMuted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun FolderGrid(
    folders: List<VideoFolder>,
    metadataMap: Map<String, MediaMetadata>,
    thumbnailCache: VideoThumbnailCache,
    remoteImageCache: RemoteImageCache,
    onOpenFolder: (VideoFolder) -> Unit,
    onPickFile: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenAbout: () -> Unit,
) {
    if (folders.isEmpty()) {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            EmptyVideosState(hasPermission = true, hasSearch = false, onPickFile = onPickFile)
            ProjectAttributionFooter(onOpenUrl = onOpenExternalUrl, onOpenAbout = onOpenAbout)
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 160.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(folders, key = { it.path }) { folder ->
            val previewMeta = metadataMap[folder.previewVideo.mediaKey]
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(ZakievColors.Surface)
                    .clickable { onOpenFolder(folder) },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 10f)
                        .background(ZakievColors.SurfaceElevated),
                ) {
                    SmartMediaImage(
                        remoteUrl = previewMeta?.preferredCardImageUrl,
                        localCacheKey = folder.previewVideo.mediaKey,
                        localUri = folder.previewVideo.uri,
                        localFilePath = folder.previewVideo.filePath,
                        durationMs = folder.previewVideo.durationMs,
                        remoteImageCache = remoteImageCache,
                        thumbnailCache = thumbnailCache,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(modifier = Modifier.fillMaxSize().background(Color(0x55000000)))
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xCC000000))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = ZakievColors.Accent,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "${folder.videoCount}",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = folder.name,
                        color = ZakievColors.TextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = TimeFormatter.formatDuration(folder.totalDurationMs),
                        color = ZakievColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        item(key = "folders_attribution_footer", span = { GridItemSpan(maxLineSpan) }) {
            ProjectAttributionFooter(
                onOpenUrl = onOpenExternalUrl,
                onOpenAbout = onOpenAbout,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun VideoDetailsModalSheet(
    video: VideoItem,
    metadata: MediaMetadata?,
    record: PlaybackRecord?,
    remoteImageCache: RemoteImageCache,
    thumbnailCache: VideoThumbnailCache,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onRefreshTmdb: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ZakievColors.Surface,
        contentColor = ZakievColors.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black),
            ) {
                SmartMediaImage(
                    remoteUrl = metadata?.preferredLandscapeImageUrl,
                    localCacheKey = video.mediaKey,
                    localUri = video.uri,
                    localFilePath = video.filePath,
                    durationMs = video.durationMs,
                    remoteImageCache = remoteImageCache,
                    thumbnailCache = thumbnailCache,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xBB141419))))
                )
                metadata?.formattedRating?.let { rating ->
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xCC000000))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = Color(0xFFFFC107),
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(text = "$rating / 10", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.Top) {
                if (!metadata?.posterUrl.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .width(74.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(10.dp)),
                    ) {
                        RemoteBitmapImage(
                            url = metadata!!.posterUrl,
                            remoteImageCache = remoteImageCache,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = metadata?.title ?: video.title,
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (metadata?.isEpisode == true) {
                        val epLabel = listOfNotNull(metadata.episodeCode, metadata.episodeTitle).joinToString(" — ")
                        if (epLabel.isNotBlank()) {
                            Text(
                                text = epLabel,
                                color = ZakievColors.Accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                    val subline = buildList {
                        metadata?.year?.let { add(it) }
                        if (video.durationMs > 0L) add(TimeFormatter.formatDuration(video.durationMs))
                        video.resolutionLabel?.let { add(it) }
                        add(video.extension)
                    }.joinToString(" • ")
                    Text(text = subline, color = ZakievColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }

            if (!metadata?.genres.isNullOrEmpty()) {
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    metadata!!.genres.forEach { genre ->
                        Surface(color = ZakievColors.SurfaceElevated, shape = RoundedCornerShape(8.dp)) {
                            Text(genre, color = ZakievColors.TextPrimary, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val playLabel = if (record != null && ResumePolicy.shouldResume(record.positionMs, record.durationMs)) {
                    "Reprendre à ${TimeFormatter.formatDuration(record.positionMs)}"
                } else {
                    "Lire maintenant"
                }
                Button(
                    onClick = onPlay,
                    colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(playLabel, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(onClick = onRefreshTmdb) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Actualiser TMDB", tint = ZakievColors.TextPrimary, modifier = Modifier.size(18.dp))
                }
            }

            if (metadata != null && metadata.overview.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                Text("Synopsis", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(4.dp))
                Text(metadata.overview, color = ZakievColors.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
            } else if (metadata == null) {
                Spacer(Modifier.height(14.dp))
                Text("Aucune fiche TMDB trouvée pour « ${video.displayName} ».", color = ZakievColors.TextSecondary, fontSize = 13.sp)
            }

            if (!metadata?.director.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text("Réalisation : ${metadata!!.director}", color = ZakievColors.TextSecondary, fontSize = 12.sp)
            }
            if (!metadata?.cast.isNullOrEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text("Avec : ${metadata!!.cast.joinToString(", ")}", color = ZakievColors.TextSecondary, fontSize = 12.sp)
            }

            Spacer(Modifier.height(14.dp))
            Text("Fichier : ${video.displayName} (${TimeFormatter.formatFileSize(video.sizeBytes)})", color = ZakievColors.TextMuted, fontSize = 11.sp)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun PermissionCard(
    onGrantClick: () -> Unit,
    onPickFileClick: () -> Unit,
) {
    Surface(
        color = ZakievColors.Surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .border(1.dp, ZakievColors.Divider, RoundedCornerShape(16.dp)),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Accéder à tes films locaux", color = ZakievColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Autorise l'accès aux vidéos pour afficher automatiquement tes dossiers MP4/MKV, ou ouvre directement un fichier manuellement.",
                color = ZakievColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onGrantClick, colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent)) {
                    Text("Autoriser")
                }
                OutlinedButton(onClick = onPickFileClick) {
                    Text("Choisir un fichier", color = ZakievColors.TextPrimary)
                }
            }
        }
    }
}

@Composable
private fun PartialAccessBanner(onGrantFullClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(ZakievColors.SurfaceElevated)
            .clickable(onClick = onGrantFullClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Accès limité à certains fichiers sélectionnés.", color = ZakievColors.TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Text("Gérer", color = ZakievColors.Accent, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun EmptyVideosState(
    hasPermission: Boolean,
    hasSearch: Boolean,
    onPickFile: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.Movie, contentDescription = null, tint = ZakievColors.TextMuted, modifier = Modifier.size(54.dp))
        Spacer(Modifier.height(14.dp))
        Text(
            text = when {
                hasSearch -> "Aucune vidéo ne correspond à ta recherche."
                !hasPermission -> "Aucun fichier affiché pour le moment."
                else -> "Aucune vidéo locale détectée."
            },
            color = ZakievColors.TextPrimary,
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Tu peux ouvrir un fichier MP4 ou MKV depuis ton téléphone, ou connecter ton PC via Zakiev Bridge.",
            color = ZakievColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onPickFile, colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent)) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Ouvrir un fichier vidéo")
        }
    }
}

@Composable
private fun MiniPlayerBar(
    playerState: PlayerUiState,
    metadata: MediaMetadata?,
    thumbnailCache: VideoThumbnailCache,
    remoteImageCache: RemoteImageCache,
    onClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onClose: () -> Unit,
) {
    val uri = remember(playerState.uriString) { runCatching { Uri.parse(playerState.uriString) }.getOrNull() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ZakievColors.SurfaceElevated)
            .navigationBarsPadding()
            .clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(ZakievColors.Divider)) {
            Box(modifier = Modifier.fillMaxWidth(playerState.progressFraction).height(2.dp).background(ZakievColors.Accent))
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(64.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black),
            ) {
                SmartMediaImage(
                    remoteUrl = metadata?.preferredLandscapeImageUrl,
                    localCacheKey = playerState.mediaKey,
                    localUri = uri,
                    localFilePath = playerState.filePath,
                    durationMs = playerState.durationMs,
                    remoteImageCache = remoteImageCache,
                    thumbnailCache = thumbnailCache,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = metadata?.playerDisplayTitle ?: playerState.title,
                    color = ZakievColors.TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${TimeFormatter.formatDuration(playerState.positionMs)} / ${TimeFormatter.formatDuration(playerState.durationMs)}",
                    color = ZakievColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(onClick = onTogglePlayPause) {
                Icon(
                    imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = "Lecture / Pause",
                    tint = Color.White,
                )
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Fermer", tint = ZakievColors.TextSecondary)
            }
        }
    }
}
