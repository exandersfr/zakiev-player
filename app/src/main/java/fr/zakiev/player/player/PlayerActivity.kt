package fr.zakiev.player.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Rational
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.zakiev.player.R
import fr.zakiev.player.ZakievApp
import fr.zakiev.player.model.PlayerUiState
import fr.zakiev.player.model.SleepTimerOption
import fr.zakiev.player.ui.theme.ZakievTheme
import fr.zakiev.player.ui.tv.LocalIsTv
import fr.zakiev.player.ui.tv.TvDeviceDetector
import fr.zakiev.player.util.AppLanguageManager
import fr.zakiev.player.util.MediaChapter
import fr.zakiev.player.util.TimeFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.roundToInt

class PlayerActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguageManager.wrapContext(newBase))
    }

    private val app: ZakievApp
        get() = application as ZakievApp

    private val controller
        get() = app.playerController

    private lateinit var audioManager: AudioManager
    private lateinit var powerManager: PowerManager

    private var isInPipModeState by mutableStateOf(false)
    private val brightnessFlow = MutableStateFlow(0.5f)
    private val volumeFlow = MutableStateFlow(0.5f)
    private var isTvDevice: Boolean = false
    private var remoteKeyHandler: ((Int) -> Boolean)? = null

    private var currentVideoLayout: VLCVideoLayout? = null
    private var suppressAutoPipOnce: Boolean = false
    private var wasInPipSession: Boolean = false
    private var manualOrientationForMediaKey: String? = null
    private var lastAutoOrientedKeyAndLandscape: Pair<String, Boolean>? = null
    private var lastRequestedUri: Uri? = null
    private var lastRequestedTitle: String? = null
    private var lastRequestedPath: String? = null
    private var lastRequestedWidth: Int = 0
    private var lastRequestedHeight: Int = 0

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                PIP_ACTION_PLAY_PAUSE -> controller.togglePlayPause()
                PIP_ACTION_REWIND_10 -> controller.seekBy(-10_000L, fast = true)
                PIP_ACTION_FORWARD_10 -> controller.seekBy(10_000L, fast = true)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isTvDevice = TvDeviceDetector.isTv(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        applyImmersiveSystemBars()

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        brightnessFlow.value = readInitialBrightness()
        volumeFlow.value = readSystemVolumeFraction()

        registerPipReceiver()
        // Only process launch intent on fresh launch or when controller has no active media (prevents config-change reset to Ep 1)
        if (savedInstanceState == null || !controller.state.value.hasMedia) {
            handleLaunchIntent(intent)
        }
        // Cleanly exit instead of showing a dead black screen after process death on a Bridge stream (empty intent)
        val hasLaunchUri = intent?.getStringExtra(EXTRA_URI) != null || intent?.data != null
        if (!hasLaunchUri && !controller.state.value.hasMedia) {
            finish()
            return
        }

        setContent {
            CompositionLocalProvider(LocalIsTv provides isTvDevice) {
                ZakievTheme {
                val playerState by controller.state.collectAsStateWithLifecycle()
                val metadataMap by app.tmdbRepository.metadataMap.collectAsStateWithLifecycle()
                var hadMediaInThisActivity by androidx.compose.runtime.remember { mutableStateOf(playerState.hasMedia) }

                // Close PlayerActivity cleanly when playback is stopped externally (e.g. notification Stop button)
                LaunchedEffect(playerState.hasMedia, playerState.errorMessage) {
                    if (playerState.hasMedia) {
                        hadMediaInThisActivity = true
                    } else if (hadMediaInThisActivity && playerState.errorMessage == null) {
                        finish()
                    }
                }

                val subtitlePickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri: Uri? ->
                    if (uri != null) {
                        controller.loadExternalSubtitle(uri)
                    }
                }

                // Keep screen awake only while actively playing in foreground/PiP
                LaunchedEffect(playerState.isPlaying) {
                    if (playerState.isPlaying) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                // Automatically rotate to landscape when a horizontal video is detected (portrait for vertical videos)
                LaunchedEffect(
                    playerState.mediaKey,
                    playerState.hasKnownVideoDimensions,
                    playerState.videoWidth,
                    playerState.videoHeight,
                    isInPipModeState,
                ) {
                    if (!isTvDevice &&
                        resources.configuration.smallestScreenWidthDp < 600 &&
                        !isInPipModeState &&
                        playerState.hasMedia &&
                        playerState.hasKnownVideoDimensions &&
                        manualOrientationForMediaKey != playerState.mediaKey
                    ) {
                        val isHorizontal = playerState.isHorizontalVideo
                        val signature = playerState.mediaKey to isHorizontal
                        if (lastAutoOrientedKeyAndLandscape != signature) {
                            lastAutoOrientedKeyAndLandscape = signature
                            requestedOrientation = if (isHorizontal) {
                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            } else {
                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                            }
                        }
                    }
                }

                // Keep Android PiP parameters & RemoteActions synced with player state
                LaunchedEffect(
                    playerState.isPlaying,
                    playerState.videoWidth,
                    playerState.videoHeight,
                    playerState.autoPipEnabled,
                ) {
                    updatePipParamsIfSupported(playerState)
                }

                PlayerScreen(
                    state = playerState,
                    progressFlow = controller.progress,
                    zoomFactorFlow = controller.zoomFactor,
                    sleepTimerRemainingFlow = controller.sleepTimerRemainingMs,
                    metadataMap = metadataMap,
                    historyFlow = app.historyStore.records,
                    remoteImageCache = app.remoteImageCache,
                    thumbnailCache = app.thumbnailCache,
                    isInPipMode = isInPipModeState,
                    brightnessFlow = brightnessFlow.asStateFlow(),
                    volumeFlow = volumeFlow.asStateFlow(),
                    getAutoFillZoomFactor = { controller.getCurrentAutoFillZoomFactor() },
                    onAttachVideoLayout = { layout ->
                        currentVideoLayout = layout
                        controller.attachVideoLayout(layout)
                    },
                    onDetachVideoLayout = { layout ->
                        if (currentVideoLayout === layout) {
                            currentVideoLayout = null
                        }
                        controller.detachVideoLayout(layout)
                    },
                    onRegisterRemoteKeyHandler = { handler ->
                        remoteKeyHandler = handler
                    },
                    onBack = {
                        suppressAutoPipOnce = true
                        if (!isTvDevice && resources.configuration.smallestScreenWidthDp < 600) {
                            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        }
                        finish()
                    },
                    onTogglePlayPause = { controller.togglePlayPause() },
                    onPlay = { controller.play() },
                    onPause = { controller.pause() },
                    onPreviousEpisode = { controller.playPreviousInPlaylist() },
                    onNextEpisode = { controller.playNextInPlaylist() },
                    onSelectEpisodeIndex = { index -> controller.playPlaylistIndex(index) },
                    onSeekTo = { targetMs, fast -> controller.seekTo(targetMs, fast) },
                    onSeekBy = { deltaMs -> controller.seekBy(deltaMs, fast = true) },
                    onRestart = { controller.restartFromBeginning() },
                    onSetSpeed = { controller.setPlaybackSpeed(it) },
                    onSetTempFastSpeed = { controller.setTempFastSpeed(it) },
                    onSelectAudioTrack = { controller.selectAudioTrack(it) },
                    onSelectSubtitleTrack = { controller.selectSubtitleTrack(it) },
                    onToggleSubtitlesQuick = { controller.toggleSubtitlesQuick() },
                    onPickExternalSubtitle = {
                        subtitlePickerLauncher.launch(
                            arrayOf(
                                "application/x-subrip",
                                "text/vtt",
                                "text/plain",
                                "application/octet-stream",
                                "*/*",
                            )
                        )
                    },
                    onAdjustSubtitleDelay = { controller.adjustSubtitleDelay(it) },
                    onResetSubtitleDelay = { controller.setSubtitleDelayMs(0L) },
                    onSelectScaleMode = { controller.setScaleMode(it) },
                    onToggleManualZoom = { controller.setManualZoomEnabled(it) },
                    onManualPinchStart = { controller.beginManualPinchZoom() },
                    onManualPinchUpdate = { controller.updateManualPinchZoom(it) },
                    onManualPinchEnd = { controller.endManualPinchZoom(it) },
                    onResetManualZoom = { controller.resetManualZoom() },
                    onSelectChapter = { chapter -> controller.seekToChapter(chapter) },
                    onToggleAutoPlayNext = { controller.setAutoPlayNextEpisode(it) },
                    onSelectSleepTimer = { option ->
                        controller.setSleepTimer(option)
                        val msg = when (option) {
                            SleepTimerOption.OFF -> getString(R.string.banner_sleep_timer_off)
                            SleepTimerOption.END_OF_VIDEO -> getString(R.string.banner_sleep_timer_end)
                            SleepTimerOption.CUSTOM -> getString(
                                R.string.banner_sleep_timer_custom,
                                formatSleepHoursMinutes(controller.state.value.sleepTimerCustomMinutes ?: 45),
                            )
                            else -> getString(R.string.banner_sleep_timer_minutes, option.minutes ?: 0)
                        }
                        controller.showBanner(msg)
                    },
                    onSelectCustomSleepTimer = { mins ->
                        controller.setCustomSleepTimer(mins)
                        controller.showBanner(
                            getString(R.string.banner_sleep_timer_custom, formatSleepHoursMinutes(mins))
                        )
                    },
                    onSkipIntro = { controller.skipIntro() },
                    onToggleAutoPip = { enabled ->
                        controller.setAutoPipEnabled(enabled)
                        updatePipParamsIfSupported(controller.state.value.copy(autoPipEnabled = enabled))
                    },
                    onEnterPip = { enterPipExplicitly() },
                    onEnterBackgroundAudio = { enterBackgroundAudioMode() },
                    onToggleOrientation = { toggleScreenOrientation() },
                    onRefreshTmdb = {
                        val s = controller.state.value
                        if (s.mediaKey.isNotBlank()) {
                            app.tmdbRepository.prefetchAsync(
                                mediaKey = s.mediaKey,
                                fileNameOrTitle = s.filePath?.let { java.io.File(it).name } ?: s.title,
                                folderName = s.folderName.takeIf { it.isNotBlank() },
                                forceRefresh = true,
                            )
                            controller.showBanner(getString(R.string.banner_tmdb_searching))
                        }
                    },
                    onBrightnessDelta = { delta -> adjustBrightness(delta) },
                    onVolumeDelta = { delta -> adjustVolume(delta) },
                    onRetry = {
                        controller.retryCurrentMedia()
                    },
                )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        suppressAutoPipOnce = false
        wasInPipSession = isInPictureInPictureMode
        isInPipModeState = isInPictureInPictureMode
        controller.setPipMode(isInPictureInPictureMode)
        applyImmersiveSystemBars()
        if (controller.state.value.hasMedia) {
            currentVideoLayout?.let { layout ->
                controller.attachVideoLayout(layout)
            }
        }
        updatePipParamsIfSupported(controller.state.value)
    }

    override fun onResume() {
        super.onResume()
        if (!isInPictureInPictureMode) {
            // Expanding PiP back to full screen triggers onResume without onStart -> clear wasInPipSession so background audio won't pause later
            wasInPipSession = false
        }
        volumeFlow.value = readSystemVolumeFraction()
        applyImmersiveSystemBars()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 8..11 auto-PiP on Home press (Android 12+ uses setAutoEnterEnabled)
        if (!isTvDevice && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val state = controller.state.value
            if (state.isPlaying && state.autoPipEnabled && !suppressAutoPipOnce && supportsPip()) {
                enterPipExplicitly()
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeState = isInPictureInPictureMode
        controller.setPipMode(isInPictureInPictureMode)
        if (isInPictureInPictureMode) {
            wasInPipSession = true
        } else {
            applyImmersiveSystemBars()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isInPictureInPictureMode) {
            // If the user explicitly dismissed the floating PiP window while screen is awake, pause playback.
            // If screen turned off or user switched to background audio, keep audio playing via PlaybackService!
            if (wasInPipSession && powerManager.isInteractive && !isChangingConfigurations) {
                controller.pause()
            }
            wasInPipSession = false
            // Detach video SurfaceView cleanly so LibVLC continues background audio seamlessly
            currentVideoLayout?.let { layout ->
                controller.detachVideoLayout(layout)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        remoteKeyHandler = null
        currentVideoLayout?.let { layout ->
            controller.detachVideoLayout(layout)
        }
        currentVideoLayout = null
        runCatching { unregisterReceiver(pipActionReceiver) }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            window.decorView.post {
                volumeFlow.value = readSystemVolumeFraction()
            }
            return super.onKeyDown(keyCode, event)
        }
        if (remoteKeyHandler?.invoke(keyCode) == true) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = intent.getStringExtra(EXTRA_URI)?.let { runCatching { Uri.parse(it) }.getOrNull() }
            ?: intent.data
        if (uri != null) {
            val isSanitizedExternal = intent.getBooleanExtra(EXTRA_FROM_EXTERNAL, false)
            val title = if (isSanitizedExternal) null else intent.getStringExtra(EXTRA_TITLE)
            val filePath = if (isSanitizedExternal) null else intent.getStringExtra(EXTRA_FILE_PATH)
            val hintWidth = if (isSanitizedExternal) 0 else intent.getIntExtra(EXTRA_VIDEO_WIDTH, 0)
            val hintHeight = if (isSanitizedExternal) 0 else intent.getIntExtra(EXTRA_VIDEO_HEIGHT, 0)
            lastRequestedUri = uri
            lastRequestedTitle = title
            lastRequestedPath = filePath
            lastRequestedWidth = hintWidth
            lastRequestedHeight = hintHeight
            manualOrientationForMediaKey = null
            lastAutoOrientedKeyAndLandscape = null
            controller.openMedia(
                uri = uri,
                explicitTitle = title,
                explicitPath = filePath,
                hintWidth = hintWidth,
                hintHeight = hintHeight,
                isFromExternal = isSanitizedExternal,
            )
        }
    }

    private fun supportsPip(): Boolean =
        !isTvDevice && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun buildPipParams(state: PlayerUiState): PictureInPictureParams {
        val (w, h) = TimeFormatter.clampPipAspectRatio(state.videoWidth, state.videoHeight)
        val actions = listOf(
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_replay_10),
                getString(R.string.action_rewind_10),
                getString(R.string.action_rewind_10),
                pipPendingIntent(PIP_ACTION_REWIND_10, 101),
            ),
            RemoteAction(
                Icon.createWithResource(
                    this,
                    if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                ),
                if (state.isPlaying) getString(R.string.action_pause) else getString(R.string.action_play),
                if (state.isPlaying) getString(R.string.action_pause) else getString(R.string.action_play),
                pipPendingIntent(PIP_ACTION_PLAY_PAUSE, 102),
            ),
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_forward_10),
                getString(R.string.action_forward_10),
                getString(R.string.action_forward_10),
                pipPendingIntent(PIP_ACTION_FORWARD_10, 103),
            ),
        )

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(w, h))
            .setActions(actions)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder
                .setAutoEnterEnabled(state.isPlaying && state.autoPipEnabled && !suppressAutoPipOnce)
                .setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun updatePipParamsIfSupported(state: PlayerUiState) {
        if (!supportsPip()) return
        runCatching {
            setPictureInPictureParams(buildPipParams(state))
        }
    }

    private fun enterPipExplicitly() {
        if (!supportsPip()) {
            controller.showBanner(getString(R.string.banner_pip_unsupported))
            return
        }
        runCatching {
            enterPictureInPictureMode(buildPipParams(controller.state.value))
        }
    }

    private fun enterBackgroundAudioMode() {
        suppressAutoPipOnce = true
        updatePipParamsIfSupported(controller.state.value)
        controller.showBanner(getString(R.string.banner_background_audio))
        moveTaskToBack(true)
    }

    private fun toggleScreenOrientation() {
        manualOrientationForMediaKey = controller.state.value.mediaKey
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun adjustBrightness(deltaFraction: Float) {
        val next = (brightnessFlow.value + deltaFraction).coerceIn(0.01f, 1.0f)
        brightnessFlow.value = next
        val params = window.attributes
        params.screenBrightness = next
        window.attributes = params
    }

    private fun adjustVolume(deltaFraction: Float) {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val next = (volumeFlow.value + deltaFraction).coerceIn(0f, 1f)
        volumeFlow.value = next
        val targetIndex = (next * maxVol).roundToInt().coerceIn(0, maxVol)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIndex, 0)
    }

    private fun readInitialBrightness(): Float {
        val attr = window.attributes.screenBrightness
        if (attr >= 0f) return attr.coerceIn(0.01f, 1f)
        val systemValue = runCatching {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(128)
        return (systemValue / 255f).coerceIn(0.05f, 1f)
    }

    private fun readSystemVolumeFraction(): Float {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (current.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
    }

    private fun applyImmersiveSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun pipPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(action).setPackage(packageName)
        return PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun registerPipReceiver() {
        val filter = IntentFilter().apply {
            addAction(PIP_ACTION_PLAY_PAUSE)
            addAction(PIP_ACTION_REWIND_10)
            addAction(PIP_ACTION_FORWARD_10)
        }
        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    companion object {
        private const val EXTRA_URI = "extra_uri"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_FILE_PATH = "extra_file_path"
        private const val EXTRA_VIDEO_WIDTH = "extra_video_width"
        private const val EXTRA_VIDEO_HEIGHT = "extra_video_height"
        private const val EXTRA_FROM_EXTERNAL = "extra_from_external"

        private const val PIP_ACTION_PLAY_PAUSE = "fr.zakiev.player.pip.PLAY_PAUSE"
        private const val PIP_ACTION_REWIND_10 = "fr.zakiev.player.pip.REWIND_10"
        private const val PIP_ACTION_FORWARD_10 = "fr.zakiev.player.pip.FORWARD_10"

        fun createIntent(
            context: Context,
            uri: Uri,
            title: String? = null,
            filePath: String? = null,
            width: Int = 0,
            height: Int = 0,
        ): Intent = Intent(context, PlayerActivity::class.java).apply {
            putExtra(EXTRA_URI, uri.toString())
            if (!title.isNullOrBlank()) putExtra(EXTRA_TITLE, title)
            if (!filePath.isNullOrBlank()) putExtra(EXTRA_FILE_PATH, filePath)
            if (width > 0 && height > 0) {
                putExtra(EXTRA_VIDEO_WIDTH, width)
                putExtra(EXTRA_VIDEO_HEIGHT, height)
            }
        }

        fun createSanitizedExternalIntent(context: Context, uri: Uri): Intent =
            Intent(context, PlayerActivity::class.java).apply {
                data = uri
                putExtra(EXTRA_URI, uri.toString())
                putExtra(EXTRA_FROM_EXTERNAL, true)
            }
    }
}
