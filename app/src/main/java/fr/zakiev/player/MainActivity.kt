package fr.zakiev.player

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.zakiev.player.player.PlayerActivity
import fr.zakiev.player.ui.library.LibraryScreen
import fr.zakiev.player.ui.library.LibraryViewModel
import fr.zakiev.player.ui.theme.ZakievTheme
import fr.zakiev.player.ui.tv.LocalIsTv
import fr.zakiev.player.ui.tv.TvDeviceDetector
import fr.zakiev.player.util.AppLanguageManager
import fr.zakiev.player.util.NetBounds

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguageManager.wrapContext(newBase))
    }

    private val viewModel: LibraryViewModel by viewModels()
    private var hasStoragePermission by mutableStateOf(false)
    private var isPartialAccess by mutableStateOf(false)
    private var isTvDevice: Boolean = false
    private var askedNotificationPermissionThisSession: Boolean = false

    private val app: ZakievApp
        get() = application as ZakievApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isTvDevice = TvDeviceDetector.isTv(this)
        val isLargeScreen = resources.configuration.smallestScreenWidthDp >= 600
        if (!isTvDevice && !isLargeScreen) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        refreshPermissionState()

        setContent {
            CompositionLocalProvider(LocalIsTv provides isTvDevice) {
                ZakievTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    refreshPermissionState()
                    if (hasStoragePermission) {
                        viewModel.refreshLibrary()
                    }
                }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { /* Best-effort: playback works even without notification permission */ }

                fun maybeAskNotificationPermissionOnce() {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !isTvDevice &&
                        !askedNotificationPermissionThisSession &&
                        !isGranted(Manifest.permission.POST_NOTIFICATIONS)
                    ) {
                        askedNotificationPermissionThisSession = true
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                val filePickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri: Uri? ->
                    if (uri != null) {
                        runCatching {
                            contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION,
                            )
                        }
                        launchPlayer(uri = uri)
                    }
                }

                LibraryScreen(
                    uiState = uiState,
                    playerStateFlow = app.playerController.state,
                    playerProgressFlow = app.playerController.progress,
                    thumbnailCache = app.thumbnailCache,
                    remoteImageCache = app.remoteImageCache,
                    getCustomTmdbApiKey = { viewModel.getUserCustomTmdbKey() },
                    hasBuiltInTmdbKey = viewModel.hasBuiltInTmdbKey(),
                    officialGithubRepo = viewModel.getOfficialGithubRepo(),
                    bridgeDownloadUrl = viewModel.getBridgeDownloadUrl(),
                    hasStoragePermission = hasStoragePermission,
                    isPartialAccess = isPartialAccess,
                    onRequestPermission = {
                        permissionLauncher.launch(requiredPermissions())
                    },
                    onPickFile = {
                        filePickerLauncher.launch(
                            arrayOf(
                                "video/*",
                                "application/x-matroska",
                                "video/x-matroska",
                            )
                        )
                    },
                    onRefresh = {
                        refreshPermissionState()
                        viewModel.refreshLibrary()
                    },
                    onSetSource = { viewModel.setSource(it) },
                    onOpenVideo = { video ->
                        maybeAskNotificationPermissionOnce()
                        launchPlayer(
                            uri = video.uri,
                            title = video.title,
                            filePath = video.filePath,
                            width = video.width,
                            height = video.height,
                        )
                    },
                    onOpenRemoteVideo = { remoteItem ->
                        val cfg = app.remoteServerClient.config.value
                        if (cfg.isConfigured && remoteItem.isAvailable) {
                            maybeAskNotificationPermissionOnce()
                            val resolved = viewModel.resolveRemotePlaylist(remoteItem)
                            app.playerController.openRemoteMedia(
                                item = remoteItem,
                                folderPlaylist = resolved.items,
                                baseUrl = cfg.baseUrl,
                                isSeriesPlaylist = resolved.isSeries,
                                playlistLabel = resolved.folderLabel,
                            )
                            startActivity(
                                Intent(this, PlayerActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                                }
                            )
                        }
                    },
                    onOpenRecord = { record ->
                        val uri = runCatching { Uri.parse(record.uriString) }.getOrNull()
                        if (uri != null) {
                            launchPlayer(
                                uri = uri,
                                title = record.title,
                                filePath = record.filePath,
                            )
                        }
                    },
                    onRemoveRecord = { viewModel.removeFromHistory(it) },
                    onMarkLocalWatched = { viewModel.markLocalVideoWatched(it) },
                    onResetLocalProgress = { viewModel.removeFromHistory(it.mediaKey) },
                    onMarkRemoteWatched = { viewModel.markRemoteItemWatched(it) },
                    onResetRemoteProgress = { viewModel.resetRemoteItemProgress(it) },
                    onSetLibrarySortOrder = { viewModel.saveLibrarySortOrder(it) },
                    onSelectFolder = { viewModel.selectFolder(it) },
                    onSelectTab = { viewModel.setTab(it) },
                    onSetLocalFilter = { viewModel.setLocalFilter(it) },
                    onOpenLocalSeries = { viewModel.openLocalSeries(it) },
                    onOpenLocalSeason = { viewModel.openLocalSeason(it) },
                    onCloseLocalSeries = { viewModel.closeLocalSeries() },
                    onSetRemoteFilter = { viewModel.setRemoteFilter(it) },
                    onSelectRemoteFolder = { viewModel.selectRemoteFolder(it) },
                    onOpenRemoteSeries = { viewModel.openRemoteSeries(it) },
                    onOpenRemoteSeason = { viewModel.openRemoteSeason(it) },
                    onCloseRemoteSeries = { viewModel.closeRemoteSeries() },
                    onNavigateBack = { viewModel.navigateBack() },
                    onSearchChange = { viewModel.updateSearchQuery(it) },
                    onPrefetchVideoMeta = { video, force ->
                        viewModel.prefetchVideoMetadata(video, force)
                    },
                    onDiscoverServers = { viewModel.discoverServers() },
                    onConnectServer = { url, pin, onSuccess ->
                        viewModel.connectToServer(url, pin, onSuccess)
                    },
                    onDisconnectServer = { viewModel.disconnectServer() },
                    onSaveSettings = { key, filterEnabled, minIdx, maxIdx, manualZoom, preferredAudioLang, appLang, autoPlayNext ->
                        viewModel.saveDurationFilter(filterEnabled, minIdx, maxIdx)
                        viewModel.saveManualZoomEnabled(manualZoom)
                        viewModel.savePreferredAudioLanguage(preferredAudioLang)
                        viewModel.saveAutoPlayNextEpisode(autoPlayNext)
                        viewModel.saveUserCustomTmdbKey(key)
                        val langChanged = viewModel.saveAppLanguage(appLang)
                        if (langChanged && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                            recreate()
                        }
                    },
                    onSaveDurationFilter = { enabled, minIdx, maxIdx ->
                        viewModel.saveDurationFilter(enabled, minIdx, maxIdx)
                    },
                    onDismissDurationOnboarding = {
                        viewModel.dismissDurationOnboarding()
                    },
                    onClearTmdbCache = { viewModel.clearTmdbCache() },
                    onOpenExternalUrl = { url -> openExternalHttpsUrl(url) },
                    onSendFeedbackEmail = { sendFeedbackEmail() },
                    onResumeActivePlayer = {
                        startActivity(
                            Intent(this, PlayerActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                            }
                        )
                    },
                    onToggleMiniPlayPause = { app.playerController.togglePlayPause() },
                    onCloseMiniPlayer = { app.playerController.stopAndClose() },
                )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshAppLanguageFromSystem()
        refreshPermissionState()
        if (hasStoragePermission) {
            viewModel.refreshLibraryIfStale()
        } else if (app.remoteServerClient.config.value.isConfigured) {
            // TV and Bridge-only users still get automatic library refresh without local storage permission
            viewModel.refreshRemoteLibrary(force = false)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!isTvDevice) {
            requestedOrientation = if (newConfig.smallestScreenWidthDp >= 600) {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            } else {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
    }

    private fun openExternalHttpsUrl(url: String) {
        if (!NetBounds.isAllowedExternalHttpsUrl(url)) return
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    private fun sendFeedbackEmail() {
        val subject = "Zakiev Player v${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE})"
        val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:")
            putExtra(Intent.EXTRA_EMAIL, arrayOf("contact@exanders.com"))
            putExtra(Intent.EXTRA_SUBJECT, subject)
        }
        val launched = runCatching {
            startActivity(emailIntent)
            true
        }.getOrDefault(false)
        if (!launched) {
            openExternalHttpsUrl("https://github.com/${viewModel.getOfficialGithubRepo()}/issues")
        }
    }

    private fun launchPlayer(
        uri: Uri,
        title: String? = null,
        filePath: String? = null,
        width: Int = 0,
        height: Int = 0,
    ) {
        startActivity(
            PlayerActivity.createIntent(
                context = this,
                uri = uri,
                title = title,
                filePath = filePath,
                width = width,
                height = height,
            )
        )
    }

    private fun requiredPermissions(): Array<String> = buildList {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                add(Manifest.permission.READ_MEDIA_VIDEO)
                add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                add(Manifest.permission.READ_MEDIA_VIDEO)
            }
            else -> {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }.toTypedArray()

    private fun refreshPermissionState() {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                val full = isGranted(Manifest.permission.READ_MEDIA_VIDEO)
                val partial = isGranted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                hasStoragePermission = full || partial
                isPartialAccess = !full && partial
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                hasStoragePermission = isGranted(Manifest.permission.READ_MEDIA_VIDEO)
                isPartialAccess = false
            }
            else -> {
                hasStoragePermission = isGranted(Manifest.permission.READ_EXTERNAL_STORAGE)
                isPartialAccess = false
            }
        }
    }

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
}
