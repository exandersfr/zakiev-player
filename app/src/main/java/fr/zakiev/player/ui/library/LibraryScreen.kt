package fr.zakiev.player.ui.library

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.UsbOff
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.zakiev.player.R
import fr.zakiev.player.data.LibrarySortOrder
import fr.zakiev.player.data.RemoteImageCache
import fr.zakiev.player.data.ResumePolicy
import fr.zakiev.player.data.VideoThumbnailCache
import fr.zakiev.player.data.WatchStatus
import fr.zakiev.player.engine.PlaybackProgress
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.model.PlaybackRecord
import fr.zakiev.player.model.PlayerUiState
import fr.zakiev.player.model.RemoteMediaItem
import fr.zakiev.player.model.VideoFolder
import fr.zakiev.player.model.VideoItem
import fr.zakiev.player.ui.components.RemoteBitmapImage
import fr.zakiev.player.ui.components.SmartMediaImage
import fr.zakiev.player.ui.theme.ZakievColors
import fr.zakiev.player.ui.tv.LocalIsTv
import fr.zakiev.player.ui.tv.TvBranding
import fr.zakiev.player.ui.tv.TvIconButton
import fr.zakiev.player.ui.tv.tvClickable
import fr.zakiev.player.ui.tv.tvFocusHighlight
import fr.zakiev.player.util.AppLanguage
import fr.zakiev.player.util.AudioLanguagePreference
import fr.zakiev.player.util.TimeFormatter
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

private val PosterScrimBrush = Brush.verticalGradient(
    0.0f to Color(0x66000000),
    0.32f to Color.Transparent,
    0.72f to Color.Transparent,
    1.0f to Color(0xCC0B0C0F),
)

private val SeasonTileScrimBrush = Brush.verticalGradient(
    listOf(Color(0xA60B0C0F), Color(0xDD0B0C0F))
)

private val EpisodeScrimBrush = Brush.verticalGradient(
    listOf(Color(0x55000000), Color.Transparent, Color(0xAA0B0C0F))
)

private val ContinueWatchingScrimBrush = Brush.verticalGradient(
    listOf(Color.Transparent, Color(0x99000000))
)

private val VideoDetailsScrimBrush = Brush.verticalGradient(
    listOf(Color.Transparent, Color(0xBB141419))
)

@Composable
fun LibraryScreen(
    uiState: LibraryUiState,
    playerStateFlow: StateFlow<PlayerUiState>,
    playerProgressFlow: StateFlow<PlaybackProgress>,
    thumbnailCache: VideoThumbnailCache,
    remoteImageCache: RemoteImageCache,
    getCustomTmdbApiKey: () -> String,
    hasBuiltInTmdbKey: Boolean,
    officialGithubRepo: String,
    bridgeDownloadUrl: String,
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
    onMarkLocalWatched: (VideoItem) -> Unit,
    onResetLocalProgress: (VideoItem) -> Unit,
    onMarkRemoteWatched: (RemoteMediaItem) -> Unit,
    onResetRemoteProgress: (RemoteMediaItem) -> Unit,
    onSetLibrarySortOrder: (LibrarySortOrder) -> Unit,
    onSelectFolder: (String?) -> Unit,
    onSelectTab: (LibraryTab) -> Unit,
    onSetLocalFilter: (LocalFilter) -> Unit,
    onOpenLocalSeries: (String) -> Unit,
    onOpenLocalSeason: (Int?) -> Unit,
    onCloseLocalSeries: () -> Unit,
    onSetRemoteFilter: (RemoteFilter) -> Unit,
    onSelectRemoteFolder: (String?) -> Unit,
    onOpenRemoteSeries: (String) -> Unit,
    onOpenRemoteSeason: (Int?) -> Unit,
    onCloseRemoteSeries: () -> Unit,
    onNavigateBack: () -> Unit,
    onSearchChange: (String) -> Unit,
    onPrefetchVideoMeta: (VideoItem, Boolean) -> Unit,
    onDiscoverServers: () -> Unit,
    onConnectServer: (url: String, pin: String, onSuccess: () -> Unit) -> Unit,
    onDisconnectServer: () -> Unit,
    onSaveSettings: (
        tmdbKey: String,
        filterEnabled: Boolean,
        minStepIndex: Int,
        maxStepIndex: Int,
        manualZoom: Boolean,
        preferredAudioLanguage: AudioLanguagePreference,
        appLanguage: AppLanguage,
        autoPlayNextEpisode: Boolean,
    ) -> Unit,
    onSaveDurationFilter: (enabled: Boolean, minStepIndex: Int, maxStepIndex: Int) -> Unit,
    onDismissDurationOnboarding: () -> Unit,
    onClearTmdbCache: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onSendFeedbackEmail: () -> Unit,
    onResumeActivePlayer: () -> Unit,
    onToggleMiniPlayPause: () -> Unit,
    onCloseMiniPlayer: () -> Unit,
) {
    val isTv = LocalIsTv.current
    var showSearch by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showHelpDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    var inspectedVideo by remember { mutableStateOf<VideoItem?>(null) }
    var inspectedRemoteItem by remember { mutableStateOf<RemoteMediaItem?>(null) }

    BackHandler(enabled = showSearch) {
        showSearch = false
        onSearchChange("")
    }

    BackHandler(enabled = uiState.canNavigateBack && !showSearch) {
        onNavigateBack()
    }

    Scaffold(
        containerColor = ZakievColors.Background,
        topBar = {
            LibraryTopBar(
                isTv = isTv,
                showSearch = showSearch,
                searchQuery = uiState.searchQuery,
                onToggleSearch = {
                    showSearch = !showSearch
                    if (!showSearch) onSearchChange("")
                },
                onSearchChange = onSearchChange,
                onRefresh = onRefresh,
                onOpenSettings = { showSettingsDialog = true },
            )
        },
        floatingActionButton = {
            val showLocalOpenFab = !isTv && uiState.source == LibrarySource.LOCAL && uiState.selectedLocalSeriesKey == null
            if (showLocalOpenFab) {
                ExtendedFloatingActionButton(
                    onClick = onPickFile,
                    containerColor = ZakievColors.SurfaceElevated,
                    contentColor = Color.White,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.border(1.dp, ZakievColors.Accent.copy(alpha = 0.65f), RoundedCornerShape(16.dp)),
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = ZakievColors.Accent,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    text = {
                        Text(
                            text = stringResource(R.string.lib_open_fab),
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                )
            }
        },
        bottomBar = {
            MiniPlayerBarHost(
                playerStateFlow = playerStateFlow,
                playerProgressFlow = playerProgressFlow,
                metadataMap = uiState.metadataMap,
                thumbnailCache = thumbnailCache,
                remoteImageCache = remoteImageCache,
                onClick = onResumeActivePlayer,
                onTogglePlayPause = onToggleMiniPlayPause,
                onClose = onCloseMiniPlayer,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Source selector bar: Téléphone | PC (Bridge) — long press PC tab opens Bridge config
            SourceSwitchRow(
                activeSource = uiState.source,
                serverConfigured = uiState.serverConfig.isConfigured,
                serverConnected = uiState.serverConnected,
                serverName = uiState.serverConfig.serverName,
                remoteCount = uiState.remoteItems.size,
                onSelectLocal = { onSetSource(LibrarySource.LOCAL) },
                onSelectServer = { onSetSource(LibrarySource.SERVER) },
                onLongClickServer = { showServerDialog = true },
            )

            if (uiState.source == LibrarySource.SERVER) {
                RemoteServerLibraryContent(
                    uiState = uiState,
                    remoteImageCache = remoteImageCache,
                    bridgeDownloadUrl = bridgeDownloadUrl,
                    onOpenServerSettings = { showServerDialog = true },
                    onRefreshServer = onRefresh,
                    onSetFilter = onSetRemoteFilter,
                    onSelectFolder = onSelectRemoteFolder,
                    onSetSortOrder = onSetLibrarySortOrder,
                    onRemoveContinueItem = { onRemoveRecord(it.mediaKey) },
                    onOpenSeries = onOpenRemoteSeries,
                    onOpenSeason = onOpenRemoteSeason,
                    onCloseSeries = onCloseRemoteSeries,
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
                    onRefresh = onRefresh,
                    onOpenSettings = { showSettingsDialog = true },
                    onSelectTab = onSelectTab,
                    onSelectFolder = onSelectFolder,
                    onSetLocalFilter = onSetLocalFilter,
                    onSetSortOrder = onSetLibrarySortOrder,
                    onOpenSeries = onOpenLocalSeries,
                    onOpenSeason = onOpenLocalSeason,
                    onCloseSeries = onCloseLocalSeries,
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
            onMarkWatched = { onMarkLocalWatched(video) },
            onResetProgress = { onResetLocalProgress(video) },
        )
    }

    // Remote PC Video TMDB + Offline sheet
    inspectedRemoteItem?.let { remoteItem ->
        val freshItem = uiState.remoteItems.firstOrNull { it.id == remoteItem.id } ?: remoteItem
        RemoteVideoDetailsModalSheet(
            item = freshItem,
            localRecord = uiState.historyMap[freshItem.mediaKey],
            remoteImageCache = remoteImageCache,
            onDismiss = { inspectedRemoteItem = null },
            onPlay = {
                inspectedRemoteItem = null
                onOpenRemoteVideo(freshItem)
            },
            onMarkWatched = { onMarkRemoteWatched(freshItem) },
            onResetProgress = { onResetRemoteProgress(freshItem) },
        )
    }

    // Zakiev Bridge Connection Dialog
    if (showServerDialog) {
        ServerConnectionDialog(
            config = uiState.serverConfig,
            bridgeDownloadUrl = bridgeDownloadUrl,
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

    // Settings Dialog (Duration Filter + TMDB + About)
    if (showSettingsDialog) {
        val currentCustomTmdbKey = remember(showSettingsDialog) { getCustomTmdbApiKey() }
        AppSettingsDialog(
            customTmdbKey = currentCustomTmdbKey,
            hasBuiltInTmdbKey = hasBuiltInTmdbKey,
            cachedTmdbCount = uiState.metadataMap.size,
            durationFilter = uiState.durationFilter,
            manualZoomEnabled = uiState.manualZoomEnabled,
            preferredAudioLanguage = uiState.preferredAudioLanguage,
            appLanguage = uiState.appLanguage,
            autoPlayNextEpisode = uiState.autoPlayNextEpisode,
            totalLocalVideos = uiState.videos.size,
            hiddenByDurationCount = uiState.hiddenByDurationCount,
            onDismiss = { showSettingsDialog = false },
            onSaveSettings = { key, filterEnabled, minIdx, maxIdx, manualZoom, preferredAudioLang, appLang, autoPlayNext ->
                onSaveSettings(key, filterEnabled, minIdx, maxIdx, manualZoom, preferredAudioLang, appLang, autoPlayNext)
                showSettingsDialog = false
            },
            onClearTmdbCache = {
                onClearTmdbCache()
                showSettingsDialog = false
            },
            onOpenHelp = {
                showSettingsDialog = false
                showHelpDialog = true
            },
            onOpenAbout = {
                showSettingsDialog = false
                showAboutDialog = true
            },
            onOpenUrl = onOpenExternalUrl,
        )
    }

    // First-launch Duration Filter Onboarding Dialog (only after storage permission granted & local videos detected)
    if (!uiState.durationFilter.onboardingCompleted && !isTv && hasStoragePermission && uiState.videos.isNotEmpty()) {
        DurationFilterOnboardingDialog(
            initialConfig = uiState.durationFilter,
            onApplyFilter = { minIdx, maxIdx ->
                onSaveDurationFilter(true, minIdx, maxIdx)
            },
            onDisableFilter = { minIdx, maxIdx ->
                onSaveDurationFilter(false, minIdx, maxIdx)
            },
            onDismiss = onDismissDurationOnboarding,
        )
    }

    if (showHelpDialog) {
        HelpAndGesturesDialog(
            officialGithubRepo = officialGithubRepo,
            onOpenUrl = onOpenExternalUrl,
            onSendFeedbackEmail = onSendFeedbackEmail,
            onDismiss = { showHelpDialog = false },
        )
    }

    if (showAboutDialog) {
        AboutAndLicensesDialog(
            officialGithubRepo = officialGithubRepo,
            onOpenHelp = {
                showAboutDialog = false
                showHelpDialog = true
            },
            onOpenUrl = onOpenExternalUrl,
            onSendFeedbackEmail = onSendFeedbackEmail,
            onDismiss = { showAboutDialog = false },
        )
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
    onLongClickServer: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val horizontalPad = if (isTv) 32.dp else 16.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPad, vertical = if (isTv) 6.dp else 4.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 12.dp else 8.dp),
    ) {
        val localTab: @Composable () -> Unit = {
            val localSelected = activeSource == LibrarySource.LOCAL
            Surface(
                color = if (localSelected) ZakievColors.SurfaceElevated else ZakievColors.Surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .tvClickable(
                        shape = RoundedCornerShape(12.dp),
                        focusedScale = 1.02f,
                        onClick = onSelectLocal,
                    )
                    .border(
                        1.dp,
                        if (localSelected) ZakievColors.Accent else ZakievColors.Divider,
                        RoundedCornerShape(12.dp),
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = if (isTv) 11.dp else 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = if (isTv) Icons.Rounded.Tv else Icons.Rounded.PhoneAndroid,
                        contentDescription = null,
                        tint = if (localSelected) ZakievColors.Accent else ZakievColors.TextSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(if (isTv) R.string.source_device_tv else R.string.source_phone),
                        color = if (localSelected) Color.White else ZakievColors.TextSecondary,
                        fontSize = if (isTv) 14.sp else 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        val serverTab: @Composable () -> Unit = {
            val serverSelected = activeSource == LibrarySource.SERVER
            Surface(
                color = if (serverSelected) ZakievColors.SurfaceElevated else ZakievColors.Surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .tvClickable(
                        shape = RoundedCornerShape(12.dp),
                        focusedScale = 1.02f,
                        onClick = onSelectServer,
                        onLongClick = onLongClickServer,
                    )
                    .border(
                        1.dp,
                        if (serverSelected) ZakievColors.Accent else ZakievColors.Divider,
                        RoundedCornerShape(12.dp),
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = if (isTv) 11.dp else 9.dp),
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
                    val displayServerLabel = TvBranding.sanitizeServerName(serverName, isTv)
                    Text(
                        text = when {
                            serverConnected && remoteCount > 0 ->
                                stringResource(
                                    if (isTv) R.string.source_server_tv_count else R.string.source_bridge_count,
                                    remoteCount,
                                )
                            displayServerLabel.isNotBlank() -> displayServerLabel
                            else -> stringResource(if (isTv) R.string.bridge_title_tv else R.string.source_pc_bridge)
                        },
                        color = if (serverSelected) Color.White else ZakievColors.TextSecondary,
                        fontSize = if (isTv) 14.sp else 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (isTv) {
            serverTab()
            localTab()
        } else {
            localTab()
            serverTab()
        }
    }
}

// ---------------------------------------------------------------------------
// PC (Zakiev Bridge) Mosaic + Series -> S1/S2/S3 -> Episodes
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemoteServerLibraryContent(
    uiState: LibraryUiState,
    remoteImageCache: RemoteImageCache,
    bridgeDownloadUrl: String,
    onOpenServerSettings: () -> Unit,
    onRefreshServer: () -> Unit,
    onSetFilter: (RemoteFilter) -> Unit,
    onSelectFolder: (String?) -> Unit,
    onSetSortOrder: (LibrarySortOrder) -> Unit,
    onRemoveContinueItem: (RemoteMediaItem) -> Unit,
    onOpenSeries: (String) -> Unit,
    onOpenSeason: (Int?) -> Unit,
    onCloseSeries: () -> Unit,
    onClickItem: (RemoteMediaItem) -> Unit,
    onInfoClick: (RemoteMediaItem) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenAbout: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val horizontalPad = if (isTv) 32.dp else 16.dp
    val gridPad = if (isTv) 32.dp else 14.dp
    val gridSpacing = if (isTv) 16.dp else 10.dp

    if (!uiState.serverConfig.isConfigured) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPad, vertical = 12.dp),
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
                                text = stringResource(if (isTv) R.string.bridge_onboard_title_tv else R.string.bridge_onboard_title_phone),
                                color = Color.White,
                                fontSize = if (isTv) 18.sp else 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(if (isTv) R.string.bridge_onboard_sub_tv else R.string.bridge_onboard_sub_phone),
                                color = ZakievColors.TextSecondary,
                                fontSize = if (isTv) 13.sp else 12.sp,
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    BridgeOnboardingStep(
                        step = "1",
                        title = stringResource(if (isTv) R.string.bridge_step1_title_tv else R.string.bridge_step1_title_phone),
                        subtitle = stringResource(if (isTv) R.string.bridge_step1_sub_tv else R.string.bridge_step1_sub_phone),
                    )
                    Spacer(Modifier.height(10.dp))
                    BridgeOnboardingStep(
                        step = "2",
                        title = stringResource(R.string.bridge_step2_title),
                        subtitle = stringResource(if (isTv) R.string.bridge_step2_sub_tv else R.string.bridge_step2_sub_phone),
                    )
                    Spacer(Modifier.height(10.dp))
                    BridgeOnboardingStep(
                        step = "3",
                        title = stringResource(if (isTv) R.string.bridge_step3_title_tv else R.string.bridge_step3_title_phone),
                        subtitle = stringResource(if (isTv) R.string.bridge_step3_sub_tv else R.string.bridge_step3_sub_phone),
                    )

                    Spacer(Modifier.height(18.dp))
                    val connectInteraction = remember { MutableInteractionSource() }
                    Button(
                        onClick = onOpenServerSettings,
                        interactionSource = connectInteraction,
                        colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusHighlight(
                                shape = RoundedCornerShape(24.dp),
                                focusedScale = 1.02f,
                                interactionSource = connectInteraction,
                            ),
                    ) {
                        Icon(Icons.Rounded.Computer, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        val foundCount = uiState.discoveredServers.size
                        Text(
                            text = when {
                                foundCount == 1 -> stringResource(R.string.bridge_connect_my_pc_detected_one, foundCount)
                                foundCount > 1 -> stringResource(R.string.bridge_connect_my_pc_detected_many, foundCount)
                                else -> stringResource(R.string.bridge_connect_my_pc)
                            },
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (!isTv) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { onOpenExternalUrl(bridgeDownloadUrl) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = null,
                                tint = ZakievColors.BridgeGreen,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.bridge_download_btn), color = ZakievColors.TextPrimary)
                        }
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

    // Drill-down: Remote Series -> Seasons (S1/S2/S3) -> Episodes
    val activeSeries = uiState.activeRemoteSeries
    if (activeSeries != null) {
        val activeSeason = uiState.selectedRemoteSeasonNumber?.let { num ->
            activeSeries.seasons.firstOrNull { it.seasonNumber == num }
        }
        if (activeSeason != null) {
            RemoteSeasonEpisodesView(
                series = activeSeries,
                season = activeSeason,
                historyMap = uiState.historyMap,
                remoteImageCache = remoteImageCache,
                onBackToSeasons = { onOpenSeason(null) },
                onSelectSeason = { onOpenSeason(it) },
                onClickEpisode = onClickItem,
                onInfoClick = onInfoClick,
                onOpenExternalUrl = onOpenExternalUrl,
                onOpenAbout = onOpenAbout,
            )
        } else {
            RemoteSeriesSeasonsView(
                series = activeSeries,
                remoteImageCache = remoteImageCache,
                onBackToLibrary = onCloseSeries,
                onSelectSeason = { onOpenSeason(it) },
                onOpenExternalUrl = onOpenExternalUrl,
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
                .padding(horizontal = horizontalPad, vertical = 6.dp)
                .tvClickable(
                    shape = RoundedCornerShape(12.dp),
                    focusedScale = 1.015f,
                    onClick = onOpenServerSettings,
                )
                .background(ZakievColors.Surface)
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
                    text = TvBranding.sanitizeServerName(uiState.serverConfig.serverName, isTv)
                        .ifBlank { uiState.serverConfig.baseUrl },
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val statusDetail = when {
                    uiState.isLoadingServer -> stringResource(R.string.remote_syncing)
                    uiState.serverError != null -> TvBranding.sanitizeText(uiState.serverError, isTv)
                    else -> stringResource(R.string.remote_status_counts, uiState.remoteOnlineCount, uiState.remoteOfflineCount)
                }
                Text(
                    text = statusDetail,
                    color = if (uiState.serverError != null) Color(0xFFFF6B78) else ZakievColors.TextSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.action_configure),
                color = ZakievColors.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(ZakievColors.Accent.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }

        // Filter & Folder chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 8.dp),
        ) {
            item("rf_all") {
                TvFilterChip(
                    selected = uiState.remoteFilter == RemoteFilter.ALL && uiState.selectedRemoteFolder == null,
                    onClick = {
                        onSetFilter(RemoteFilter.ALL)
                        onSelectFolder(null)
                    },
                    label = { Text(stringResource(R.string.filter_all_count, uiState.allGroupedRemoteEntries.size)) },
                )
            }
            item("rf_movies") {
                TvFilterChip(
                    selected = uiState.remoteFilter == RemoteFilter.MOVIES,
                    onClick = { onSetFilter(RemoteFilter.MOVIES) },
                    label = { Text(stringResource(R.string.filter_movies)) },
                )
            }
            item("rf_series") {
                TvFilterChip(
                    selected = uiState.remoteFilter == RemoteFilter.SERIES,
                    onClick = { onSetFilter(RemoteFilter.SERIES) },
                    label = { Text(stringResource(R.string.filter_series)) },
                )
            }
            item("rf_sort") {
                LibrarySortChip(
                    currentSort = uiState.librarySortOrder,
                    onSelectSort = onSetSortOrder,
                )
            }
            item("rf_online") {
                TvFilterChip(
                    selected = uiState.remoteFilter == RemoteFilter.ONLINE,
                    onClick = { onSetFilter(RemoteFilter.ONLINE) },
                    label = { Text(stringResource(R.string.filter_online_count, uiState.remoteOnlineCount)) },
                )
            }
            if (uiState.remoteOfflineCount > 0) {
                item("rf_offline") {
                    TvFilterChip(
                        selected = uiState.remoteFilter == RemoteFilter.OFFLINE,
                        onClick = { onSetFilter(RemoteFilter.OFFLINE) },
                        label = { Text(stringResource(R.string.filter_offline_count, uiState.remoteOfflineCount)) },
                    )
                }
            }
            items(uiState.remoteFolders, key = { "rfolder_$it" }) { folder ->
                TvFilterChip(
                    selected = uiState.selectedRemoteFolder == folder,
                    onClick = {
                        onSelectFolder(if (uiState.selectedRemoteFolder == folder) null else folder)
                    },
                    label = { Text(folder) },
                )
            }
        }

        val entries = uiState.groupedRemoteEntries
        PullToRefreshBox(
            isRefreshing = uiState.isLoadingServer,
            onRefresh = onRefreshServer,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            if (uiState.isLoadingServer && uiState.remoteItems.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ZakievColors.Accent)
                }
            } else if (entries.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 32.dp, vertical = 48.dp),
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
                        text = stringResource(
                            when {
                                uiState.serverError != null -> if (isTv) R.string.remote_offline_tv else R.string.remote_offline_phone
                                isTv -> R.string.remote_empty_tv
                                else -> R.string.remote_empty_phone
                            }
                        ),
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = uiState.serverError?.let { TvBranding.sanitizeText(it, isTv) }
                            ?: stringResource(if (isTv) R.string.remote_empty_hint_tv else R.string.remote_empty_hint_phone),
                        color = ZakievColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onRefreshServer,
                            colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                        ) {
                            Text(stringResource(R.string.action_retry))
                        }
                        OutlinedButton(onClick = onOpenServerSettings) {
                            Text(stringResource(R.string.action_configure), color = Color.White)
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    ProjectAttributionFooter(
                        onOpenUrl = onOpenExternalUrl,
                        onOpenAbout = onOpenAbout,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = if (isTv) 144.dp else 108.dp),
                    contentPadding = PaddingValues(horizontal = gridPad, vertical = if (isTv) 14.dp else 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                    verticalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (uiState.remoteContinueWatching.isNotEmpty() &&
                        uiState.remoteFilter == RemoteFilter.ALL &&
                        uiState.selectedRemoteFolder == null &&
                        uiState.searchQuery.isBlank()
                    ) {
                        item(key = "remote_continue_watching_section", span = { GridItemSpan(maxLineSpan) }) {
                            RemoteContinueWatchingSection(
                                items = uiState.remoteContinueWatching,
                                historyMap = uiState.historyMap,
                                remoteImageCache = remoteImageCache,
                                onOpenItem = onClickItem,
                                onRemoveItem = onRemoveContinueItem,
                            )
                        }
                    }

                    items(entries, key = { it.stableKey }) { entry ->
                        when (entry) {
                            is RemoteCatalogEntry.Series -> {
                                val sCount = entry.seasons.size
                                val seasonBadge = if (sCount > 1) {
                                    "S${entry.seasons.first().seasonNumber}–S${entry.seasons.last().seasonNumber}"
                                } else {
                                    "S${entry.seasons.first().seasonNumber}"
                                }
                                val seasonsText = stringResource(
                                    if (sCount > 1) R.string.season_count_many else R.string.season_count_one,
                                    sCount,
                                )
                                val subline = buildList {
                                    entry.year?.let { add(it) }
                                    add(seasonsText)
                                }.joinToString(" • ")

                                MosaicPosterCard(
                                    title = entry.title,
                                    subtitle = subline,
                                    topLeftBadge = seasonBadge,
                                    topLeftIsSeries = true,
                                    topLeftIsOffline = entry.onlineCount == 0,
                                    ratingText = entry.rating?.let { MediaMetadata.formatRating(it) },
                                    watchPositionMs = 0L,
                                    watchDurationMs = 0L,
                                    dimCard = entry.onlineCount == 0,
                                    onClick = { onOpenSeries(entry.seriesKey) },
                                    onInfoClick = null,
                                    posterContent = {
                                        RemoteBitmapImage(
                                            url = entry.posterUrl ?: entry.backdropUrl,
                                            remoteImageCache = remoteImageCache,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    },
                                )
                            }
                            is RemoteCatalogEntry.Movie -> {
                                val item = entry.item
                                val meta = item.tmdb
                                val (watchPos, watchDur) = resolveRemoteWatchProgress(item, uiState.historyMap[item.mediaKey])
                                val subline = buildList {
                                    meta?.year?.let { add(it) }
                                    if (item.sizeBytes > 0L) add(TimeFormatter.formatFileSize(item.sizeBytes))
                                }.joinToString(" • ").ifBlank { item.folderName }

                                MosaicPosterCard(
                                    title = meta?.title?.ifBlank { item.title } ?: item.title,
                                    subtitle = subline,
                                    topLeftBadge = if (!item.isAvailable) stringResource(R.string.badge_offline) else item.extension,
                                    topLeftIsSeries = false,
                                    topLeftIsOffline = !item.isAvailable,
                                    ratingText = meta?.formattedRating,
                                    watchPositionMs = watchPos,
                                    watchDurationMs = watchDur,
                                    dimCard = !item.isAvailable,
                                    onClick = { onClickItem(item) },
                                    onInfoClick = { onInfoClick(item) },
                                    posterContent = {
                                        RemoteBitmapImage(
                                            url = meta?.preferredPosterImageUrl,
                                            remoteImageCache = remoteImageCache,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    },
                                )
                            }
                        }
                    }
                    item(key = "remote_attribution_footer", span = { GridItemSpan(maxLineSpan) }) {
                        ProjectAttributionFooter(
                            onOpenUrl = onOpenExternalUrl,
                            onOpenAbout = onOpenAbout,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteSeriesSeasonsView(
    series: RemoteCatalogEntry.Series,
    remoteImageCache: RemoteImageCache,
    onBackToLibrary: () -> Unit,
    onSelectSeason: (Int) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenAbout: () -> Unit,
) {
    val isTv = LocalIsTv.current
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (isTv) 210.dp else 152.dp),
        contentPadding = PaddingValues(horizontal = if (isTv) 32.dp else 16.dp, vertical = if (isTv) 14.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "rseries_header", span = { GridItemSpan(maxLineSpan) }) {
            SeriesOverviewHeader(
                title = series.title,
                year = series.year,
                rating = series.rating,
                genres = series.genres,
                overview = series.overview,
                seasonCount = series.seasons.size,
                episodeCount = series.episodeCount,
                backLabel = stringResource(R.string.lib_pc_library),
                onBack = onBackToLibrary,
                onRefreshTmdb = null,
                posterContent = {
                    RemoteBitmapImage(
                        url = series.posterUrl ?: series.backdropUrl,
                        remoteImageCache = remoteImageCache,
                        modifier = Modifier.fillMaxSize(),
                    )
                },
            )
        }

        item(key = "rseasons_label", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = stringResource(R.string.lib_seasons_heading),
                color = ZakievColors.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        items(series.seasons, key = { "rseason_${series.seriesKey}_${it.seasonNumber}" }) { season ->
            val previewImg = season.episodes.firstOrNull { !it.item.tmdb?.stillUrl.isNullOrBlank() }?.item?.tmdb?.stillUrl
                ?: series.backdropUrl
                ?: series.posterUrl
            val statusText = if (season.onlineCount == 0) {
                stringResource(R.string.badge_offline)
            } else if (season.onlineCount < season.episodes.size) {
                stringResource(R.string.season_online_ratio, season.onlineCount, season.episodes.size)
            } else {
                null
            }
            SeasonMosaicTile(
                seasonNumber = season.seasonNumber,
                episodeCount = season.episodes.size,
                statusText = statusText,
                isOffline = season.onlineCount == 0,
                onClick = { onSelectSeason(season.seasonNumber) },
                backgroundContent = {
                    RemoteBitmapImage(
                        url = previewImg,
                        remoteImageCache = remoteImageCache,
                        modifier = Modifier.fillMaxSize(),
                    )
                },
            )
        }

        item(key = "rseries_footer", span = { GridItemSpan(maxLineSpan) }) {
            ProjectAttributionFooter(onOpenUrl = onOpenExternalUrl, onOpenAbout = onOpenAbout)
        }
    }
}

@Composable
private fun RemoteSeasonEpisodesView(
    series: RemoteCatalogEntry.Series,
    season: RemoteSeasonGroup,
    historyMap: Map<String, PlaybackRecord>,
    remoteImageCache: RemoteImageCache,
    onBackToSeasons: () -> Unit,
    onSelectSeason: (Int) -> Unit,
    onClickEpisode: (RemoteMediaItem) -> Unit,
    onInfoClick: (RemoteMediaItem) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenAbout: () -> Unit,
) {
    val isTv = LocalIsTv.current
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (isTv) 220.dp else 156.dp),
        contentPadding = PaddingValues(horizontal = if (isTv) 32.dp else 14.dp, vertical = if (isTv) 14.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "rep_nav", span = { GridItemSpan(maxLineSpan) }) {
            SeasonDrillHeader(
                seriesTitle = series.title,
                activeSeasonNumber = season.seasonNumber,
                allSeasonNumbers = series.seasons.map { it.seasonNumber },
                episodeCount = season.episodes.size,
                onBack = onBackToSeasons,
                onSelectSeason = onSelectSeason,
            )
        }

        items(season.episodes, key = { "rep_${it.item.id}" }) { ep ->
            val item = ep.item
            val meta = item.tmdb
            val code = String.format(Locale.US, "S%02dE%02d", ep.seasonNumber, ep.episodeNumber)
            val epTitle = meta?.episodeTitle?.ifBlank { null } ?: item.title
            val (watchPos, watchDur) = resolveRemoteWatchProgress(item, historyMap[item.mediaKey])
            val subline = buildList {
                meta?.runtimeMinutes?.let { add("${it} min") }
                if (item.sizeBytes > 0L) add(TimeFormatter.formatFileSize(item.sizeBytes))
            }.joinToString(" • ").ifBlank { item.extension }

            EpisodeMosaicCard(
                code = code,
                title = epTitle,
                subtitle = subline,
                watchPositionMs = watchPos,
                watchDurationMs = watchDur,
                isOffline = !item.isAvailable,
                onClick = { onClickEpisode(item) },
                onInfoClick = { onInfoClick(item) },
                thumbnailContent = {
                    RemoteBitmapImage(
                        url = meta?.preferredLandscapeImageUrl ?: series.backdropUrl ?: series.posterUrl,
                        remoteImageCache = remoteImageCache,
                        modifier = Modifier.fillMaxSize(),
                    )
                },
            )
        }

        item(key = "rep_footer", span = { GridItemSpan(maxLineSpan) }) {
            ProjectAttributionFooter(onOpenUrl = onOpenExternalUrl, onOpenAbout = onOpenAbout)
        }
    }
}

// ---------------------------------------------------------------------------
// Local (Téléphone) Mosaic + Series -> S1/S2/S3 -> Episodes
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalLibraryContent(
    uiState: LibraryUiState,
    thumbnailCache: VideoThumbnailCache,
    remoteImageCache: RemoteImageCache,
    hasStoragePermission: Boolean,
    isPartialAccess: Boolean,
    onRequestPermission: () -> Unit,
    onPickFile: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectTab: (LibraryTab) -> Unit,
    onSelectFolder: (String?) -> Unit,
    onSetLocalFilter: (LocalFilter) -> Unit,
    onSetSortOrder: (LibrarySortOrder) -> Unit,
    onOpenSeries: (String) -> Unit,
    onOpenSeason: (Int?) -> Unit,
    onCloseSeries: () -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    onOpenRecord: (PlaybackRecord) -> Unit,
    onRemoveRecord: (String) -> Unit,
    onPrefetchVideoMeta: (VideoItem, Boolean) -> Unit,
    onInspectVideo: (VideoItem) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenAbout: () -> Unit,
) {
    // Drill-down: Local Series -> Seasons (S1/S2/S3) -> Episodes
    val activeSeries = uiState.activeLocalSeries
    if (activeSeries != null) {
        val activeSeason = uiState.selectedLocalSeasonNumber?.let { num ->
            activeSeries.seasons.firstOrNull { it.seasonNumber == num }
        }
        if (activeSeason != null) {
            LocalSeasonEpisodesView(
                series = activeSeries,
                season = activeSeason,
                historyMap = uiState.historyMap,
                thumbnailCache = thumbnailCache,
                remoteImageCache = remoteImageCache,
                onBackToSeasons = { onOpenSeason(null) },
                onSelectSeason = { onOpenSeason(it) },
                onOpenVideo = onOpenVideo,
                onInspectVideo = onInspectVideo,
                onPrefetchVideoMeta = onPrefetchVideoMeta,
                onOpenExternalUrl = onOpenExternalUrl,
                onOpenAbout = onOpenAbout,
            )
        } else {
            LocalSeriesSeasonsView(
                series = activeSeries,
                thumbnailCache = thumbnailCache,
                remoteImageCache = remoteImageCache,
                onBackToLibrary = onCloseSeries,
                onSelectSeason = { onOpenSeason(it) },
                onRefreshSeriesTmdb = {
                    activeSeries.seasons.flatMap { it.episodes }.take(25).forEach { ep ->
                        onPrefetchVideoMeta(ep.video, true)
                    }
                },
                onOpenExternalUrl = onOpenExternalUrl,
                onOpenAbout = onOpenAbout,
            )
        }
        return
    }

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
            localFilter = uiState.localFilter,
            librarySortOrder = uiState.librarySortOrder,
            folders = uiState.visibleFolders,
            selectedFolderPath = uiState.selectedFolderPath,
            totalEntries = uiState.allGroupedLocalEntries.size,
            onSelectTab = onSelectTab,
            onSetLocalFilter = onSetLocalFilter,
            onSetSortOrder = onSetSortOrder,
            onSelectFolder = onSelectFolder,
        )

        PullToRefreshBox(
            isRefreshing = uiState.isScanning,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            if (uiState.isScanning && uiState.videos.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = ZakievColors.Accent)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.lib_scanning_local),
                            color = ZakievColors.TextSecondary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            } else if (uiState.activeTab == LibraryTab.FOLDERS) {
                FolderGrid(
                    folders = uiState.visibleFolders,
                    metadataMap = uiState.metadataMap,
                    thumbnailCache = thumbnailCache,
                    remoteImageCache = remoteImageCache,
                    onOpenFolder = { onSelectFolder(it.path) },
                    onPickFile = onPickFile,
                    onOpenExternalUrl = onOpenExternalUrl,
                    onOpenAbout = onOpenAbout,
                )
            } else {
                val isTvLocal = LocalIsTv.current
                val entries = uiState.groupedLocalEntries
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = if (isTvLocal) 144.dp else 108.dp),
                    contentPadding = PaddingValues(
                        start = if (isTvLocal) 32.dp else 14.dp,
                        end = if (isTvLocal) 32.dp else 14.dp,
                        top = if (isTvLocal) 12.dp else 8.dp,
                        bottom = if (isTvLocal) 32.dp else 84.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(if (isTvLocal) 16.dp else 10.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isTvLocal) 18.dp else 14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (uiState.continueWatching.isNotEmpty() &&
                        uiState.selectedFolderPath == null &&
                        uiState.searchQuery.isBlank() &&
                        uiState.localFilter == LocalFilter.ALL
                    ) {
                        item(key = "continue_watching_section", span = { GridItemSpan(maxLineSpan) }) {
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

                    if (entries.isEmpty()) {
                        item(key = "empty_videos", span = { GridItemSpan(maxLineSpan) }) {
                            EmptyVideosState(
                                hasPermission = hasStoragePermission,
                                hasSearch = uiState.searchQuery.isNotBlank(),
                                hiddenByDurationCount = uiState.hiddenByDurationCount,
                                onPickFile = onPickFile,
                                onOpenSettings = onOpenSettings,
                            )
                        }
                    } else {
                        item(key = "videos_section_title", span = { GridItemSpan(maxLineSpan) }) {
                            val title = uiState.selectedFolderPath?.let { path ->
                                uiState.visibleFolders.firstOrNull { it.path == path }?.name
                                    ?: uiState.folders.firstOrNull { it.path == path }?.name
                                    ?: stringResource(R.string.lib_folder_fallback)
                            } ?: stringResource(
                                when (uiState.localFilter) {
                                    LocalFilter.MOVIES -> R.string.filter_movies
                                    LocalFilter.SERIES -> R.string.filter_series
                                    LocalFilter.ALL -> R.string.lib_library_heading
                                }
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = title,
                                    color = ZakievColors.TextPrimary,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (uiState.hiddenByDurationCount > 0) {
                                        Text(
                                            text = stringResource(R.string.lib_hidden_count, uiState.hiddenByDurationCount),
                                            color = ZakievColors.Accent,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable(onClick = onOpenSettings)
                                                .padding(horizontal = 4.dp, vertical = 2.dp),
                                        )
                                    }
                                    Text(
                                        text = stringResource(
                                            if (entries.size > 1) R.string.lib_title_count_many else R.string.lib_title_count_one,
                                            entries.size,
                                        ),
                                        color = ZakievColors.TextSecondary,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }

                        items(entries, key = { it.stableKey }) { entry ->
                            when (entry) {
                                is LocalCatalogEntry.Series -> {
                                    val preview = entry.previewVideo
                                    LaunchedEffect(preview.mediaKey) {
                                        if (uiState.metadataMap[preview.mediaKey] == null) {
                                            onPrefetchVideoMeta(preview, false)
                                        }
                                    }
                                    val sCount = entry.seasons.size
                                    val seasonBadge = if (sCount > 1) {
                                        "S${entry.seasons.first().seasonNumber}–S${entry.seasons.last().seasonNumber}"
                                    } else {
                                        "S${entry.seasons.first().seasonNumber}"
                                    }
                                    val seasonsText = stringResource(
                                        if (sCount > 1) R.string.season_count_many else R.string.season_count_one,
                                        sCount,
                                    )
                                    val subline = buildList {
                                        entry.year?.let { add(it) }
                                        add(seasonsText)
                                    }.joinToString(" • ")

                                    MosaicPosterCard(
                                        title = entry.title,
                                        subtitle = subline,
                                        topLeftBadge = seasonBadge,
                                        topLeftIsSeries = true,
                                        topLeftIsOffline = false,
                                        ratingText = entry.rating?.let { MediaMetadata.formatRating(it) },
                                        watchPositionMs = 0L,
                                        watchDurationMs = 0L,
                                        dimCard = false,
                                        onClick = { onOpenSeries(entry.seriesKey) },
                                        onInfoClick = null,
                                        posterContent = {
                                            SmartMediaImage(
                                                remoteUrl = entry.posterUrl ?: entry.backdropUrl,
                                                localCacheKey = preview.mediaKey,
                                                localUri = preview.uri,
                                                localFilePath = preview.filePath,
                                                durationMs = preview.durationMs,
                                                remoteImageCache = remoteImageCache,
                                                thumbnailCache = thumbnailCache,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        },
                                    )
                                }
                                is LocalCatalogEntry.Movie -> {
                                    val video = entry.video
                                    val meta = entry.metadata
                                    val record = uiState.historyMap[video.mediaKey]
                                    LaunchedEffect(video.mediaKey) {
                                        if (meta == null) {
                                            onPrefetchVideoMeta(video, false)
                                        }
                                    }
                                    val subline = buildList {
                                        meta?.year?.let { add(it) }
                                        if (video.durationMs > 0L) add(TimeFormatter.formatDuration(video.durationMs))
                                        video.resolutionLabel?.let { add(it) }
                                    }.joinToString(" • ").ifBlank { video.extension }

                                    MosaicPosterCard(
                                        title = meta?.title?.ifBlank { video.title } ?: video.title,
                                        subtitle = subline,
                                        topLeftBadge = video.resolutionLabel ?: video.extension,
                                        topLeftIsSeries = false,
                                        topLeftIsOffline = false,
                                        ratingText = meta?.formattedRating,
                                        watchPositionMs = record?.positionMs ?: 0L,
                                        watchDurationMs = record?.durationMs?.takeIf { it > 0L } ?: video.durationMs,
                                        dimCard = false,
                                        onClick = { onOpenVideo(video) },
                                        onInfoClick = { onInspectVideo(video) },
                                        posterContent = {
                                            SmartMediaImage(
                                                remoteUrl = meta?.preferredPosterImageUrl,
                                                localCacheKey = video.mediaKey,
                                                localUri = video.uri,
                                                localFilePath = video.filePath,
                                                durationMs = video.durationMs,
                                                remoteImageCache = remoteImageCache,
                                                thumbnailCache = thumbnailCache,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }

                    item(key = "local_attribution_footer", span = { GridItemSpan(maxLineSpan) }) {
                        ProjectAttributionFooter(
                            onOpenUrl = onOpenExternalUrl,
                            onOpenAbout = onOpenAbout,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalSeriesSeasonsView(
    series: LocalCatalogEntry.Series,
    thumbnailCache: VideoThumbnailCache,
    remoteImageCache: RemoteImageCache,
    onBackToLibrary: () -> Unit,
    onSelectSeason: (Int) -> Unit,
    onRefreshSeriesTmdb: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenAbout: () -> Unit,
) {
    val preview = series.previewVideo
    val isTv = LocalIsTv.current
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (isTv) 210.dp else 152.dp),
        contentPadding = PaddingValues(horizontal = if (isTv) 32.dp else 16.dp, vertical = if (isTv) 14.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "lseries_header", span = { GridItemSpan(maxLineSpan) }) {
            SeriesOverviewHeader(
                title = series.title,
                year = series.year,
                rating = series.rating,
                genres = series.genres,
                overview = series.overview,
                seasonCount = series.seasons.size,
                episodeCount = series.episodeCount,
                backLabel = stringResource(R.string.source_phone),
                onBack = onBackToLibrary,
                onRefreshTmdb = onRefreshSeriesTmdb,
                posterContent = {
                    SmartMediaImage(
                        remoteUrl = series.posterUrl ?: series.backdropUrl,
                        localCacheKey = preview.mediaKey,
                        localUri = preview.uri,
                        localFilePath = preview.filePath,
                        durationMs = preview.durationMs,
                        remoteImageCache = remoteImageCache,
                        thumbnailCache = thumbnailCache,
                        modifier = Modifier.fillMaxSize(),
                    )
                },
            )
        }

        item(key = "lseasons_label", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = stringResource(R.string.lib_seasons_heading),
                color = ZakievColors.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        items(series.seasons, key = { "lseason_${series.seriesKey}_${it.seasonNumber}" }) { season ->
            val firstEp = season.episodes.first()
            val previewImg = season.episodes.firstOrNull { !it.metadata?.stillUrl.isNullOrBlank() }?.metadata?.stillUrl
                ?: series.backdropUrl
                ?: series.posterUrl
            SeasonMosaicTile(
                seasonNumber = season.seasonNumber,
                episodeCount = season.episodes.size,
                statusText = null,
                isOffline = false,
                onClick = { onSelectSeason(season.seasonNumber) },
                backgroundContent = {
                    SmartMediaImage(
                        remoteUrl = previewImg,
                        localCacheKey = firstEp.video.mediaKey,
                        localUri = firstEp.video.uri,
                        localFilePath = firstEp.video.filePath,
                        durationMs = firstEp.video.durationMs,
                        remoteImageCache = remoteImageCache,
                        thumbnailCache = thumbnailCache,
                        modifier = Modifier.fillMaxSize(),
                    )
                },
            )
        }

        item(key = "lseries_footer", span = { GridItemSpan(maxLineSpan) }) {
            ProjectAttributionFooter(onOpenUrl = onOpenExternalUrl, onOpenAbout = onOpenAbout)
        }
    }
}

@Composable
private fun LocalSeasonEpisodesView(
    series: LocalCatalogEntry.Series,
    season: LocalSeasonGroup,
    historyMap: Map<String, PlaybackRecord>,
    thumbnailCache: VideoThumbnailCache,
    remoteImageCache: RemoteImageCache,
    onBackToSeasons: () -> Unit,
    onSelectSeason: (Int) -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    onInspectVideo: (VideoItem) -> Unit,
    onPrefetchVideoMeta: (VideoItem, Boolean) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenAbout: () -> Unit,
) {
    val isTv = LocalIsTv.current
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (isTv) 220.dp else 156.dp),
        contentPadding = PaddingValues(horizontal = if (isTv) 32.dp else 14.dp, vertical = if (isTv) 14.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "lep_nav", span = { GridItemSpan(maxLineSpan) }) {
            SeasonDrillHeader(
                seriesTitle = series.title,
                activeSeasonNumber = season.seasonNumber,
                allSeasonNumbers = series.seasons.map { it.seasonNumber },
                episodeCount = season.episodes.size,
                onBack = onBackToSeasons,
                onSelectSeason = onSelectSeason,
            )
        }

        items(season.episodes, key = { "lep_${it.video.id}" }) { ep ->
            val video = ep.video
            val meta = ep.metadata
            val record = historyMap[video.mediaKey]
            LaunchedEffect(video.mediaKey) {
                if (meta == null) {
                    onPrefetchVideoMeta(video, false)
                }
            }
            val code = String.format(Locale.US, "S%02dE%02d", ep.seasonNumber, ep.episodeNumber)
            val epTitle = meta?.episodeTitle?.ifBlank { null } ?: video.title
            val subline = buildList {
                if (video.durationMs > 0L) add(TimeFormatter.formatDuration(video.durationMs))
                video.resolutionLabel?.let { add(it) }
            }.joinToString(" • ").ifBlank { video.extension }

            EpisodeMosaicCard(
                code = code,
                title = epTitle,
                subtitle = subline,
                watchPositionMs = record?.positionMs ?: 0L,
                watchDurationMs = record?.durationMs?.takeIf { it > 0L } ?: video.durationMs,
                isOffline = false,
                onClick = { onOpenVideo(video) },
                onInfoClick = { onInspectVideo(video) },
                thumbnailContent = {
                    SmartMediaImage(
                        remoteUrl = meta?.preferredLandscapeImageUrl ?: series.backdropUrl ?: series.posterUrl,
                        localCacheKey = video.mediaKey,
                        localUri = video.uri,
                        localFilePath = video.filePath,
                        durationMs = video.durationMs,
                        remoteImageCache = remoteImageCache,
                        thumbnailCache = thumbnailCache,
                        modifier = Modifier.fillMaxSize(),
                    )
                },
            )
        }

        item(key = "lep_footer", span = { GridItemSpan(maxLineSpan) }) {
            ProjectAttributionFooter(onOpenUrl = onOpenExternalUrl, onOpenAbout = onOpenAbout)
        }
    }
}

// ---------------------------------------------------------------------------
// Shared Mosaic Cards & Series/Season Components
// ---------------------------------------------------------------------------

private fun resolveRemoteWatchProgress(
    item: RemoteMediaItem,
    localRecord: PlaybackRecord?,
): Pair<Long, Long> {
    val remoteUpdatedMs = item.progressUpdatedAtSec * 1000L
    if (item.progressDurationMs > 0L && (localRecord == null || remoteUpdatedMs > localRecord.lastPlayedAt)) {
        return item.progressPositionMs to item.progressDurationMs
    }
    if (localRecord != null && localRecord.durationMs > 0L) {
        return localRecord.positionMs to localRecord.durationMs
    }
    if (item.progressDurationMs > 0L) {
        return item.progressPositionMs to item.progressDurationMs
    }
    return 0L to 0L
}

/**
 * Fine Netflix-style progress bar placed right below movie posters & episode thumbnails:
 * - Red (`#E50914`) proportional bar once watched >= min(5%, 3 min) and < 95%
 * - Full green (`#22C55E`) bar once watched >= 95% (completed)
 * - Hidden when unwatched / under the start threshold
 */
@Composable
private fun ThumbnailWatchProgressBar(
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    when (ResumePolicy.watchStatus(positionMs, durationMs)) {
        WatchStatus.UNWATCHED -> Unit
        WatchStatus.COMPLETED -> {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color(0xFF22C55E)),
            )
        }
        WatchStatus.IN_PROGRESS -> {
            val frac = ResumePolicy.progressFraction(positionMs, durationMs).coerceIn(0.04f, 1f)
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color(0x38FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(frac)
                        .height(3.dp)
                        .background(Color(0xFFE50914)),
                )
            }
        }
    }
}

@Composable
private fun RemoteContinueWatchingSection(
    items: List<RemoteMediaItem>,
    historyMap: Map<String, PlaybackRecord>,
    remoteImageCache: RemoteImageCache,
    onOpenItem: (RemoteMediaItem) -> Unit,
    onRemoveItem: (RemoteMediaItem) -> Unit,
) {
    val isTv = LocalIsTv.current
    Column(modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)) {
        Text(
            text = stringResource(R.string.lib_continue_watching),
            color = ZakievColors.TextPrimary,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp),
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
            contentPadding = PaddingValues(vertical = if (isTv) 4.dp else 0.dp),
        ) {
            items(items, key = { "rcw_${it.id}" }) { item ->
                val (pos, dur) = resolveRemoteWatchProgress(item, historyMap[item.mediaKey])
                val remaining = (dur - pos).coerceAtLeast(0L)
                Column(
                    modifier = Modifier
                        .width(if (isTv) 244.dp else 196.dp)
                        .tvClickable(
                            shape = RoundedCornerShape(12.dp),
                            focusedScale = if (isTv) 1.05f else 1.02f,
                            onClick = { onOpenItem(item) },
                            onLongClick = { onRemoveItem(item) },
                        )
                        .background(ZakievColors.Surface),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .background(ZakievColors.SurfaceElevated),
                    ) {
                        RemoteBitmapImage(
                            url = item.tmdb?.preferredLandscapeImageUrl ?: item.tmdb?.preferredCardImageUrl,
                            remoteImageCache = remoteImageCache,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(ContinueWatchingScrimBrush)
                        )
                        if (!isTv) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x99000000))
                                    .clickable(onClick = { onRemoveItem(item) }),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_remove),
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        val pillText = if (dur > 0L) {
                            stringResource(R.string.lib_remaining_time, TimeFormatter.formatDuration(remaining))
                        } else {
                            TimeFormatter.formatDuration(pos)
                        }
                        Text(
                            text = pillText,
                            color = Color.White,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(horizontal = 7.dp, vertical = 6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xB8000000))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    ThumbnailWatchProgressBar(positionMs = pos, durationMs = dur)
                    Text(
                        text = item.displayTitle,
                        color = ZakievColors.TextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MosaicPosterCard(
    title: String,
    subtitle: String,
    topLeftBadge: String?,
    topLeftIsSeries: Boolean,
    topLeftIsOffline: Boolean,
    ratingText: String?,
    watchPositionMs: Long,
    watchDurationMs: Long,
    dimCard: Boolean,
    onClick: () -> Unit,
    onInfoClick: (() -> Unit)?,
    posterContent: @Composable () -> Unit,
) {
    val isTv = LocalIsTv.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (dimCard) Modifier.alpha(0.72f) else Modifier)
            .tvClickable(
                shape = RoundedCornerShape(12.dp),
                focusedScale = if (isTv) 1.06f else 1.02f,
                onClick = onClick,
                onLongClick = onInfoClick,
            )
            .background(ZakievColors.Surface)
            .border(
                width = 1.dp,
                color = if (topLeftIsOffline) Color(0x55F59E0B) else ZakievColors.Divider.copy(alpha = 0.7f),
                shape = RoundedCornerShape(12.dp),
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .background(ZakievColors.SurfaceElevated),
        ) {
            posterContent()

            // Subtle dark top/bottom gradient scrim
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(PosterScrimBrush)
            )

            // Top badges row (prevents overlap between top-left badge and top-right rating on narrow cards)
            if (!topLeftBadge.isNullOrBlank() || !ratingText.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!topLeftBadge.isNullOrBlank()) {
                        val badgeBg = when {
                            topLeftIsOffline -> Color(0xE6D97706)
                            topLeftIsSeries -> Color(0xE6FF3B1D)
                            else -> Color(0xB80B0C0F)
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clip(RoundedCornerShape(6.dp))
                                .background(badgeBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (topLeftIsOffline) {
                                Icon(
                                    imageVector = Icons.Rounded.UsbOff,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(10.dp),
                                )
                                Spacer(Modifier.width(3.dp))
                            }
                            Text(
                                text = topLeftBadge,
                                color = Color.White,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    if (!ratingText.isNullOrBlank()) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "★ $ratingText",
                            color = Color(0xFFFDE047),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xC80B0C0F))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            // Bottom-right subtle TMDB info button (phone touch; on TV use long-press OK to avoid D-Pad focus traps)
            if (onInfoClick != null && !isTv) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color(0xB80B0C0F))
                        .clickable(onClick = onInfoClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = stringResource(R.string.cd_tmdb_details),
                        tint = Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }

        // Fine red (in-progress >= min(5%, 3m)) or green (completed >= 95%) bar right under thumbnail
        ThumbnailWatchProgressBar(
            positionMs = watchPositionMs,
            durationMs = watchDurationMs,
        )

        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
            Text(
                text = title,
                color = ZakievColors.TextPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = ZakievColors.TextSecondary,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeriesOverviewHeader(
    title: String,
    year: String?,
    rating: Double?,
    genres: List<String>,
    overview: String,
    seasonCount: Int,
    episodeCount: Int,
    backLabel: String,
    onBack: () -> Unit,
    onRefreshTmdb: (() -> Unit)?,
    posterContent: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .tvClickable(
                        shape = RoundedCornerShape(10.dp),
                        focusedScale = 1.04f,
                        onClick = onBack,
                    )
                    .background(ZakievColors.Surface)
                    .border(1.dp, ZakievColors.Divider, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = backLabel,
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.weight(1f))
            if (onRefreshTmdb != null) {
                TvIconButton(onClick = onRefreshTmdb) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_tmdb_info),
                        tint = ZakievColors.TextSecondary,
                    )
                }
            }
        }

        Surface(
            color = ZakievColors.Surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, ZakievColors.Divider, RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Box(
                        modifier = Modifier
                            .width(86.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ZakievColors.SurfaceElevated),
                    ) {
                        posterContent()
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        val seasonsText = stringResource(
                            if (seasonCount > 1) R.string.season_count_many else R.string.season_count_one,
                            seasonCount,
                        )
                        val epShortText = stringResource(R.string.episode_count_short, episodeCount)
                        val metaLine = buildList {
                            year?.let { add(it) }
                            rating?.takeIf { it > 0.0 }?.let { add("★ ${MediaMetadata.formatRating(it)}") }
                            add(seasonsText)
                            add(epShortText)
                        }.joinToString(" • ")
                        Text(
                            text = metaLine,
                            color = ZakievColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                        if (genres.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                genres.take(3).forEach { genre ->
                                    Surface(
                                        color = ZakievColors.SurfaceElevated,
                                        shape = RoundedCornerShape(7.dp),
                                    ) {
                                        Text(
                                            text = genre,
                                            color = ZakievColors.TextPrimary,
                                            fontSize = 10.5.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (overview.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = overview,
                        color = ZakievColors.TextSecondary,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SeasonMosaicTile(
    seasonNumber: Int,
    episodeCount: Int,
    statusText: String?,
    isOffline: Boolean,
    onClick: () -> Unit,
    backgroundContent: @Composable () -> Unit,
) {
    val isTv = LocalIsTv.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isOffline) Modifier.alpha(0.72f) else Modifier)
            .tvClickable(
                shape = RoundedCornerShape(14.dp),
                focusedScale = if (isTv) 1.05f else 1.02f,
                onClick = onClick,
            )
            .background(ZakievColors.Surface)
            .border(1.dp, ZakievColors.Divider, RoundedCornerShape(14.dp)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .background(ZakievColors.SurfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            backgroundContent()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SeasonTileScrimBrush)
            )
            Text(
                text = "S$seasonNumber",
                color = Color.White,
                fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-1).sp,
            )
            if (!statusText.isNullOrBlank()) {
                Text(
                    text = statusText,
                    color = Color.White,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isOffline) Color(0xE6D97706) else Color(0xB80B0C0F))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp)) {
            Text(
                text = stringResource(R.string.season_numbered, seasonNumber),
                color = ZakievColors.TextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(
                    if (episodeCount > 1) R.string.episode_count_many else R.string.episode_count_one,
                    episodeCount,
                ),
                color = ZakievColors.TextSecondary,
                fontSize = 11.5.sp,
            )
        }
    }
}

@Composable
private fun SeasonDrillHeader(
    seriesTitle: String,
    activeSeasonNumber: Int,
    allSeasonNumbers: List<Int>,
    episodeCount: Int,
    onBack: () -> Unit,
    onSelectSeason: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .tvClickable(
                        shape = RoundedCornerShape(10.dp),
                        focusedScale = 1.04f,
                        onClick = onBack,
                    )
                    .background(ZakievColors.Surface)
                    .border(1.dp, ZakievColors.Divider, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = seriesTitle,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.season_drill_meta, activeSeasonNumber, episodeCount),
                color = ZakievColors.TextSecondary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }

        if (allSeasonNumbers.size > 1) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 4.dp),
            ) {
                items(allSeasonNumbers, key = { "sp_$it" }) { num ->
                    TvFilterChip(
                        selected = num == activeSeasonNumber,
                        onClick = { onSelectSeason(num) },
                        label = { Text("S$num") },
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeMosaicCard(
    code: String,
    title: String,
    subtitle: String,
    watchPositionMs: Long,
    watchDurationMs: Long,
    isOffline: Boolean,
    onClick: () -> Unit,
    onInfoClick: () -> Unit,
    thumbnailContent: @Composable () -> Unit,
) {
    val isTv = LocalIsTv.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isOffline) Modifier.alpha(0.72f) else Modifier)
            .tvClickable(
                shape = RoundedCornerShape(12.dp),
                focusedScale = if (isTv) 1.05f else 1.02f,
                onClick = onClick,
                onLongClick = onInfoClick,
            )
            .background(ZakievColors.Surface)
            .border(
                1.dp,
                if (isOffline) Color(0x55F59E0B) else ZakievColors.Divider.copy(alpha = 0.7f),
                RoundedCornerShape(12.dp),
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(ZakievColors.SurfaceElevated),
        ) {
            thumbnailContent()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(EpisodeScrimBrush)
            )
            Text(
                text = code,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0xE6FF3B1D))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            if (isOffline) {
                Text(
                    text = stringResource(R.string.badge_offline),
                    color = Color.White,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xE6D97706))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
            if (!isTv) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color(0xB80B0C0F))
                        .clickable(onClick = onInfoClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = stringResource(R.string.cd_episode_info),
                        tint = Color.White,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        ThumbnailWatchProgressBar(
            positionMs = watchPositionMs,
            durationMs = watchDurationMs,
        )
        Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp)) {
            Text(
                text = title,
                color = ZakievColors.TextPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 16.sp,
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = ZakievColors.TextSecondary,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
private fun LibraryTopBar(
    isTv: Boolean,
    showSearch: Boolean,
    searchQuery: String,
    onToggleSearch: () -> Unit,
    onSearchChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ZakievColors.Background)
            .statusBarsPadding()
            .padding(
                horizontal = if (isTv) 32.dp else 16.dp,
                vertical = if (isTv) 14.dp else 10.dp,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ZakievBrandBadge(isBridge = false, size = if (isTv) 38.dp else 34.dp)
            Spacer(Modifier.width(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = TvBranding.appName(isTv),
                    color = ZakievColors.TextPrimary,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isTv) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "TV",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(ZakievColors.Accent)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            if (isTv) {
                TvIconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh),
                        tint = ZakievColors.TextPrimary,
                    )
                }
            }
            TvIconButton(onClick = onToggleSearch) {
                Icon(
                    imageVector = if (showSearch) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = stringResource(R.string.action_search),
                    tint = ZakievColors.TextPrimary,
                )
            }
            TvIconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.settings_title),
                    tint = ZakievColors.TextPrimary,
                )
            }
        }

        AnimatedVisibility(visible = showSearch) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text(stringResource(R.string.lib_search_placeholder), color = ZakievColors.TextMuted) },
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
    localFilter: LocalFilter,
    librarySortOrder: LibrarySortOrder,
    folders: List<VideoFolder>,
    selectedFolderPath: String?,
    totalEntries: Int,
    onSelectTab: (LibraryTab) -> Unit,
    onSetLocalFilter: (LocalFilter) -> Unit,
    onSetSortOrder: (LibrarySortOrder) -> Unit,
    onSelectFolder: (String?) -> Unit,
) {
    val isTv = LocalIsTv.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = if (isTv) 32.dp else 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 8.dp),
    ) {
        item(key = "tab_all") {
            TvFilterChip(
                selected = activeTab == LibraryTab.VIDEOS && selectedFolderPath == null && localFilter == LocalFilter.ALL,
                onClick = {
                    onSelectTab(LibraryTab.VIDEOS)
                    onSelectFolder(null)
                    onSetLocalFilter(LocalFilter.ALL)
                },
                label = { Text(stringResource(R.string.filter_all_count, totalEntries)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.VideoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            )
        }
        item(key = "tab_movies") {
            TvFilterChip(
                selected = activeTab == LibraryTab.VIDEOS && localFilter == LocalFilter.MOVIES,
                onClick = { onSetLocalFilter(LocalFilter.MOVIES) },
                label = { Text(stringResource(R.string.filter_movies)) },
            )
        }
        item(key = "tab_series") {
            TvFilterChip(
                selected = activeTab == LibraryTab.VIDEOS && localFilter == LocalFilter.SERIES,
                onClick = { onSetLocalFilter(LocalFilter.SERIES) },
                label = { Text(stringResource(R.string.filter_series)) },
            )
        }
        if (activeTab == LibraryTab.VIDEOS) {
            item(key = "tab_sort") {
                LibrarySortChip(
                    currentSort = librarySortOrder,
                    onSelectSort = onSetSortOrder,
                )
            }
        }
        item(key = "tab_folders") {
            TvFilterChip(
                selected = activeTab == LibraryTab.FOLDERS,
                onClick = { onSelectTab(LibraryTab.FOLDERS) },
                label = { Text(stringResource(R.string.filter_folders_count, folders.size)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            )
        }
        items(folders, key = { it.path }) { folder ->
            TvFilterChip(
                selected = activeTab == LibraryTab.VIDEOS && selectedFolderPath == folder.path,
                onClick = { onSelectFolder(folder.path) },
                label = { Text("${folder.name} (${folder.videoCount})") },
            )
        }
    }
}

@Composable
private fun LibrarySortChip(
    currentSort: LibrarySortOrder,
    onSelectSort: (LibrarySortOrder) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val sortLabelRes: (LibrarySortOrder) -> Int = { order ->
        when (order) {
            LibrarySortOrder.TITLE -> R.string.sort_title
            LibrarySortOrder.RECENT -> R.string.sort_recent
            LibrarySortOrder.RATING -> R.string.sort_rating
            LibrarySortOrder.YEAR -> R.string.sort_year
        }
    }

    Box {
        TvFilterChip(
            selected = currentSort != LibrarySortOrder.TITLE,
            onClick = { expanded = true },
            label = { Text(stringResource(sortLabelRes(currentSort))) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Sort,
                    contentDescription = stringResource(R.string.cd_sort_library),
                    modifier = Modifier.size(16.dp),
                )
            },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = ZakievColors.SurfaceElevated,
        ) {
            LibrarySortOrder.entries.forEach { order ->
                val isSelected = order == currentSort
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(sortLabelRes(order)),
                            color = if (isSelected) ZakievColors.Accent else ZakievColors.TextPrimary,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = 13.sp,
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = ZakievColors.Accent,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    } else null,
                    onClick = {
                        expanded = false
                        onSelectSort(order)
                    },
                )
            }
        }
    }
}

@Composable
private fun TvFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        leadingIcon = leadingIcon,
        colors = chipColors(),
        interactionSource = interactionSource,
        modifier = Modifier.tvFocusHighlight(
            shape = RoundedCornerShape(8.dp),
            borderWidth = 2.dp,
            focusedScale = 1.06f,
            interactionSource = interactionSource,
        ),
    )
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
    Column(modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)) {
        Text(
            text = stringResource(R.string.lib_continue_watching),
            color = ZakievColors.TextPrimary,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp),
        )
        LazyRow(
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
    val isTv = LocalIsTv.current
    val uri = remember(record.uriString) { runCatching { Uri.parse(record.uriString) }.getOrNull() }
    Column(
        modifier = Modifier
            .width(if (isTv) 244.dp else 196.dp)
            .tvClickable(
                shape = RoundedCornerShape(14.dp),
                focusedScale = if (isTv) 1.05f else 1.02f,
                onClick = onClick,
                onLongClick = onRemove,
            )
            .background(ZakievColors.Surface),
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
                    .background(ContinueWatchingScrimBrush)
            )
            if (!isTv) {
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
                        contentDescription = stringResource(R.string.cd_remove),
                        tint = Color.White,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            val pillText = if (record.durationMs > 0L) {
                stringResource(R.string.lib_remaining_time, TimeFormatter.formatDuration(record.remainingMs))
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
        }
        ThumbnailWatchProgressBar(
            positionMs = record.positionMs,
            durationMs = record.durationMs,
        )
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
    val isTv = LocalIsTv.current
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (isTv) 216.dp else 160.dp),
        contentPadding = PaddingValues(horizontal = if (isTv) 32.dp else 16.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(folders, key = { it.path }) { folder ->
            val previewMeta = metadataMap[folder.previewVideo.mediaKey]
            Column(
                modifier = Modifier
                    .tvClickable(
                        shape = RoundedCornerShape(14.dp),
                        focusedScale = if (isTv) 1.05f else 1.02f,
                        onClick = { onOpenFolder(folder) },
                    )
                    .background(ZakievColors.Surface),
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
    onMarkWatched: () -> Unit,
    onResetProgress: () -> Unit,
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
                        .background(VideoDetailsScrimBrush)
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
                val playLabel = when {
                    record != null && ResumePolicy.shouldResume(record.positionMs, record.durationMs) ->
                        stringResource(R.string.details_resume_at, TimeFormatter.formatDuration(record.positionMs))
                    record != null && ResumePolicy.isCompleted(record.positionMs, record.durationMs) ->
                        stringResource(R.string.details_watch_again)
                    else ->
                        stringResource(R.string.details_play_now)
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
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.cd_refresh_tmdb), tint = ZakievColors.TextPrimary, modifier = Modifier.size(18.dp))
                }
            }

            val watchPos = record?.positionMs ?: 0L
            val watchDur = record?.durationMs?.takeIf { it > 0L } ?: video.durationMs
            val watchStatus = ResumePolicy.watchStatus(watchPos, watchDur)
            val showMarkWatched = watchStatus != WatchStatus.COMPLETED
            val showResetProgress = record != null && watchPos > 0L
            if (showMarkWatched || showResetProgress) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (showMarkWatched) {
                        val watchedInteraction = remember { MutableInteractionSource() }
                        OutlinedButton(
                            onClick = onMarkWatched,
                            interactionSource = watchedInteraction,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .tvFocusHighlight(
                                    shape = RoundedCornerShape(20.dp),
                                    focusedScale = 1.03f,
                                    interactionSource = watchedInteraction,
                                ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = Color(0xFF22C55E),
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_mark_watched),
                                color = ZakievColors.TextPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (showResetProgress) {
                        val resetInteraction = remember { MutableInteractionSource() }
                        OutlinedButton(
                            onClick = onResetProgress,
                            interactionSource = resetInteraction,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .tvFocusHighlight(
                                    shape = RoundedCornerShape(20.dp),
                                    focusedScale = 1.03f,
                                    interactionSource = resetInteraction,
                                ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay,
                                contentDescription = null,
                                tint = ZakievColors.TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_reset_progress),
                                color = ZakievColors.TextPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (metadata != null && metadata.overview.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.label_synopsis), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(4.dp))
                Text(metadata.overview, color = ZakievColors.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
            } else if (metadata == null) {
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.details_tmdb_not_found_file, video.displayName), color = ZakievColors.TextSecondary, fontSize = 13.sp)
            }

            if (!metadata?.director.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.label_director, metadata!!.director!!), color = ZakievColors.TextSecondary, fontSize = 12.sp)
            }
            if (!metadata?.cast.isNullOrEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.label_cast, metadata!!.cast.joinToString(", ")), color = ZakievColors.TextSecondary, fontSize = 12.sp)
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.details_file_info, video.displayName, TimeFormatter.formatFileSize(video.sizeBytes)),
                color = ZakievColors.TextMuted,
                fontSize = 11.sp,
            )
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
            Text(stringResource(R.string.perm_title), color = ZakievColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.perm_desc),
                color = ZakievColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onGrantClick, colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent)) {
                    Text(stringResource(R.string.perm_allow_btn))
                }
                OutlinedButton(onClick = onPickFileClick) {
                    Text(stringResource(R.string.perm_pick_file_btn), color = ZakievColors.TextPrimary)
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
        Text(
            text = stringResource(R.string.perm_partial_banner),
            color = ZakievColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.perm_manage_btn),
            color = ZakievColors.Accent,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(ZakievColors.Accent.copy(alpha = 0.14f))
                .padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyVideosState(
    hasPermission: Boolean,
    hasSearch: Boolean,
    hiddenByDurationCount: Int = 0,
    onPickFile: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
) {
    val isTv = LocalIsTv.current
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
                hasSearch -> stringResource(R.string.empty_search)
                !hasPermission -> stringResource(R.string.empty_no_permission)
                hiddenByDurationCount > 0 -> stringResource(R.string.empty_hidden_by_duration, hiddenByDurationCount)
                else -> stringResource(R.string.empty_no_local)
            },
            color = ZakievColors.TextPrimary,
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(
                when {
                    hiddenByDurationCount > 0 && !hasSearch -> R.string.empty_hint_duration
                    isTv -> R.string.empty_hint_tv
                    else -> R.string.empty_hint_phone
                }
            ),
            color = ZakievColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(16.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hiddenByDurationCount > 0 && onOpenSettings != null) {
                OutlinedButton(onClick = onOpenSettings) {
                    Text(stringResource(R.string.empty_adjust_filter_btn), color = ZakievColors.TextPrimary)
                }
            }
            Button(onClick = onPickFile, colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent)) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.empty_open_file_btn))
            }
        }
    }
}

@Composable
private fun MiniPlayerBarHost(
    playerStateFlow: StateFlow<PlayerUiState>,
    playerProgressFlow: StateFlow<PlaybackProgress>,
    metadataMap: Map<String, MediaMetadata>,
    thumbnailCache: VideoThumbnailCache,
    remoteImageCache: RemoteImageCache,
    onClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onClose: () -> Unit,
) {
    val playerState by playerStateFlow.collectAsStateWithLifecycle()
    AnimatedVisibility(visible = playerState.hasMedia) {
        MiniPlayerBar(
            playerState = playerState,
            playerProgressFlow = playerProgressFlow,
            metadata = metadataMap[playerState.mediaKey],
            thumbnailCache = thumbnailCache,
            remoteImageCache = remoteImageCache,
            onClick = onClick,
            onTogglePlayPause = onTogglePlayPause,
            onClose = onClose,
        )
    }
}

@Composable
private fun MiniPlayerBar(
    playerState: PlayerUiState,
    playerProgressFlow: StateFlow<PlaybackProgress>,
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
            .tvClickable(
                shape = RoundedCornerShape(0.dp),
                focusedScale = 1.0f,
                onClick = onClick,
            ),
    ) {
        MiniPlayerProgressRail(
            progressFlow = playerProgressFlow,
            fallbackDurationMs = playerState.durationMs,
        )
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
                MiniPlayerTimeText(
                    progressFlow = playerProgressFlow,
                    fallbackDurationMs = playerState.durationMs,
                )
            }
            TvIconButton(onClick = onTogglePlayPause) {
                Icon(
                    imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.cd_play_pause),
                    tint = Color.White,
                )
            }
            TvIconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close), tint = ZakievColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressRail(
    progressFlow: StateFlow<PlaybackProgress>,
    fallbackDurationMs: Long,
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    val duration = progress.durationMs.takeIf { it > 0L } ?: fallbackDurationMs
    val fraction = if (duration > 0L) (progress.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f
    Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(ZakievColors.Divider)) {
        Box(modifier = Modifier.fillMaxWidth(fraction).height(2.dp).background(ZakievColors.Accent))
    }
}

@Composable
private fun MiniPlayerTimeText(
    progressFlow: StateFlow<PlaybackProgress>,
    fallbackDurationMs: Long,
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    val duration = progress.durationMs.takeIf { it > 0L } ?: fallbackDurationMs
    Text(
        text = "${TimeFormatter.formatDuration(progress.positionMs)} / ${TimeFormatter.formatDuration(duration)}",
        color = ZakievColors.TextSecondary,
        style = MaterialTheme.typography.bodySmall,
    )
}
