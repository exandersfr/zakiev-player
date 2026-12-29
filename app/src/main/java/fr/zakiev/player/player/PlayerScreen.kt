package fr.zakiev.player.player

import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.zakiev.player.R
import fr.zakiev.player.data.RemoteImageCache
import fr.zakiev.player.data.VideoThumbnailCache
import fr.zakiev.player.engine.PlaybackProgress
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.model.PlaybackRecord
import fr.zakiev.player.model.PlayerUiState
import fr.zakiev.player.model.SleepTimerOption
import fr.zakiev.player.model.VideoScaleMode
import fr.zakiev.player.ui.components.SmartMediaImage
import fr.zakiev.player.ui.theme.ZakievColors
import fr.zakiev.player.ui.tv.LocalIsTv
import fr.zakiev.player.ui.tv.PlayerRemoteAction
import fr.zakiev.player.ui.tv.PlayerRemoteKeyMapper
import fr.zakiev.player.ui.tv.TvIconButton
import fr.zakiev.player.ui.tv.tvClickable
import fr.zakiev.player.ui.tv.tvFocusHighlight
import fr.zakiev.player.util.MediaChapter
import fr.zakiev.player.util.TimeFormatter
import fr.zakiev.player.util.VideoZoomMath
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.roundToInt

private val ControlsScrimBrush = Brush.verticalGradient(
    0.0f to Color(0xB3000000),
    0.26f to Color(0x28000000),
    0.68f to Color(0x28000000),
    1.0f to Color(0xCC000000),
)

private data class DoubleTapHud(
    val isForward: Boolean,
    val totalSeconds: Int,
    val nonce: Int,
)

private data class HorizontalScrubHud(
    val targetMs: Long,
    val deltaMs: Long,
)

@Composable
fun PlayerScreen(
    state: PlayerUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    zoomFactorFlow: StateFlow<Float>,
    sleepTimerRemainingFlow: StateFlow<Long?>,
    metadataMap: Map<String, MediaMetadata>,
    historyFlow: StateFlow<Map<String, PlaybackRecord>>,
    remoteImageCache: RemoteImageCache,
    thumbnailCache: VideoThumbnailCache,
    isInPipMode: Boolean,
    brightnessFlow: StateFlow<Float>,
    volumeFlow: StateFlow<Float>,
    getAutoFillZoomFactor: () -> Float,
    onAttachVideoLayout: (VLCVideoLayout) -> Unit,
    onDetachVideoLayout: (VLCVideoLayout) -> Unit,
    onRegisterRemoteKeyHandler: (((Int) -> Boolean)?) -> Unit,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onSelectEpisodeIndex: (Int) -> Unit,
    onSeekTo: (targetMs: Long, fast: Boolean) -> Unit,
    onSeekBy: (deltaMs: Long) -> Unit,
    onRestart: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetTempFastSpeed: (Boolean) -> Unit,
    onSelectAudioTrack: (Int) -> Unit,
    onSelectSubtitleTrack: (Int) -> Unit,
    onToggleSubtitlesQuick: () -> Unit,
    onPickExternalSubtitle: () -> Unit,
    onAdjustSubtitleDelay: (Long) -> Unit,
    onResetSubtitleDelay: () -> Unit,
    onSelectScaleMode: (VideoScaleMode) -> Unit,
    onToggleManualZoom: (Boolean) -> Unit,
    onManualPinchStart: () -> Float,
    onManualPinchUpdate: (Float) -> Unit,
    onManualPinchEnd: (Float) -> Unit,
    onResetManualZoom: () -> Unit,
    onSelectChapter: (MediaChapter) -> Unit,
    onToggleAutoPlayNext: (Boolean) -> Unit,
    onSelectSleepTimer: (SleepTimerOption) -> Unit,
    onSelectCustomSleepTimer: (Int) -> Unit,
    onSkipIntro: () -> Unit,
    onToggleAutoPip: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
    onEnterBackgroundAudio: () -> Unit,
    onToggleOrientation: () -> Unit,
    onRefreshTmdb: () -> Unit,
    onBrightnessDelta: (Float) -> Unit,
    onVolumeDelta: (Float) -> Unit,
    onRetry: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val isTv = LocalIsTv.current
    val latestState by rememberUpdatedState(state)
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val playPauseFocusRequester = remember { FocusRequester() }
    val errorRetryFocusRequester = remember { FocusRequester() }
    val upNextPlayFocusRequester = remember { FocusRequester() }

    val currentMetadata = metadataMap[state.mediaKey]
    val displayTitle = currentMetadata?.playerDisplayTitle ?: state.title

    var controlsVisible by remember { mutableStateOf(true) }
    var isScreenLocked by remember { mutableStateOf(false) }
    var showUnlockControl by remember { mutableStateOf(false) }
    var unlockHideTrigger by remember { mutableIntStateOf(0) }
    val latestScreenLocked by rememberUpdatedState(isScreenLocked)
    var isScrubbingBar by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf<PlayerSheetType?>(null) }
    var sidePanel by remember { mutableStateOf(PlayerSidePanelType.NONE) }
    var showRemainingTime by remember { mutableStateOf(false) }
    var hideTrigger by remember { mutableIntStateOf(0) }

    var doubleTapHud by remember { mutableStateOf<DoubleTapHud?>(null) }
    var scrubHud by remember { mutableStateOf<HorizontalScrubHud?>(null) }
    var showBrightnessHud by remember { mutableStateOf(false) }
    var showVolumeHud by remember { mutableStateOf(false) }
    var showManualZoomHud by remember { mutableStateOf(false) }
    var isPinchingManualZoom by remember { mutableStateOf(false) }
    var manualZoomHudHideNonce by remember { mutableIntStateOf(0) }
    var activePinchAutoFillZoom by remember { mutableFloatStateOf(VideoZoomMath.MIN_MANUAL_ZOOM) }
    var wasNearAutoFillOnPinch by remember { mutableStateOf(false) }
    var wasAtMinOnPinch by remember { mutableStateOf(false) }

    var upNextCancelled by remember(state.mediaKey) { mutableStateOf(false) }
    var upNextSecondsLeft by remember(state.mediaKey, state.isEnded) { mutableIntStateOf(5) }

    var lastFastSeekAt by remember { mutableLongStateOf(0L) }
    var videoLayoutRef by remember { mutableStateOf<VLCVideoLayout?>(null) }

    // Pressing system Back while screen is touch-locked flashes the Unlock pill instead of exiting
    BackHandler(enabled = isScreenLocked) {
        showUnlockControl = true
        unlockHideTrigger += 1
    }

    // Pressing system Back while a side panel is open closes the panel instead of exiting the video
    BackHandler(enabled = !isScreenLocked && sidePanel != PlayerSidePanelType.NONE) {
        sidePanel = PlayerSidePanelType.NONE
    }

    // On Android TV, pressing Back while controls overlay is visible hides the overlay first
    BackHandler(enabled = !isScreenLocked && isTv && controlsVisible && activeSheet == null && sidePanel == PlayerSidePanelType.NONE) {
        controlsVisible = false
    }

    // Auto-unlock screen when entering PiP, on playback error, or when a standalone video finishes
    LaunchedEffect(isInPipMode, state.errorMessage, state.isEnded, state.canAutoPlayNext) {
        if (isScreenLocked && (isInPipMode || state.errorMessage != null || (state.isEnded && !state.canAutoPlayNext))) {
            isScreenLocked = false
            showUnlockControl = false
            if (!isInPipMode && state.errorMessage == null && state.isEnded) {
                controlsVisible = true
            }
        }
    }

    // Auto-hide the Unlock pill after 2.5 seconds so locked playback stays completely unobstructed
    LaunchedEffect(isScreenLocked, showUnlockControl, unlockHideTrigger) {
        if (isScreenLocked && showUnlockControl) {
            delay(2500L)
            showUnlockControl = false
        }
    }

    // Auto-hide controls after 3.5 seconds while playing
    LaunchedEffect(
        controlsVisible,
        state.isPlaying,
        isScrubbingBar,
        activeSheet,
        sidePanel,
        isInPipMode,
        hideTrigger,
    ) {
        if (isInPipMode) {
            controlsVisible = false
            activeSheet = null
            sidePanel = PlayerSidePanelType.NONE
            return@LaunchedEffect
        }
        if (controlsVisible && state.isPlaying && !isScrubbingBar && activeSheet == null && sidePanel == PlayerSidePanelType.NONE) {
            delay(3500L)
            controlsVisible = false
        }
    }

    // Clear double-tap ripple HUD shortly after last tap
    LaunchedEffect(doubleTapHud?.nonce) {
        if (doubleTapHud != null) {
            delay(750L)
            doubleTapHud = null
        }
    }

    // Auto-hide manual zoom HUD shortly after fingers lift
    LaunchedEffect(manualZoomHudHideNonce, isPinchingManualZoom) {
        if (showManualZoomHud && !isPinchingManualZoom) {
            delay(800L)
            showManualZoomHud = false
        }
    }

    // Up-next 5s autoplay countdown when series episode ends (respects toggle & sleep timer)
    LaunchedEffect(state.isEnded, state.canAutoPlayNext, upNextCancelled, isInPipMode) {
        if (state.isEnded && state.canAutoPlayNext && !upNextCancelled && !isInPipMode) {
            upNextSecondsLeft = 5
            while (upNextSecondsLeft > 0) {
                delay(1000L)
                upNextSecondsLeft -= 1
            }
            if (!upNextCancelled && latestState.isEnded && latestState.canAutoPlayNext) {
                onNextEpisode()
            }
        }
    }

    fun pokeAutoHide() {
        hideTrigger += 1
    }

    fun triggerSeekHud(isForward: Boolean) {
        val delta = if (isForward) 10_000L else -10_000L
        onSeekBy(delta)
        val prev = doubleTapHud?.takeIf { it.isForward == isForward }?.totalSeconds ?: 0
        doubleTapHud = DoubleTapHud(
            isForward = isForward,
            totalSeconds = prev + 10,
            nonce = (doubleTapHud?.nonce ?: 0) + 1,
        )
    }

    DisposableEffect(Unit) {
        onRegisterRemoteKeyHandler { keyCode ->
            if (isInPipMode || latestScreenLocked) return@onRegisterRemoteKeyHandler false
            val hasModal = activeSheet != null ||
                sidePanel != PlayerSidePanelType.NONE ||
                latestState.errorMessage != null ||
                (latestState.isEnded && latestState.canAutoPlayNext && !upNextCancelled)
            when (PlayerRemoteKeyMapper.mapKeyDown(keyCode, controlsVisible, hasModal)) {
                PlayerRemoteAction.TOGGLE_PLAY_PAUSE -> {
                    onTogglePlayPause()
                    controlsVisible = true
                    pokeAutoHide()
                    true
                }
                PlayerRemoteAction.PLAY -> {
                    onPlay()
                    controlsVisible = true
                    pokeAutoHide()
                    true
                }
                PlayerRemoteAction.PAUSE -> {
                    onPause()
                    controlsVisible = true
                    pokeAutoHide()
                    true
                }
                PlayerRemoteAction.SEEK_BACKWARD_10S -> {
                    triggerSeekHud(isForward = false)
                    pokeAutoHide()
                    true
                }
                PlayerRemoteAction.SEEK_FORWARD_10S -> {
                    triggerSeekHud(isForward = true)
                    pokeAutoHide()
                    true
                }
                PlayerRemoteAction.PREVIOUS_EPISODE -> {
                    onPreviousEpisode()
                    controlsVisible = true
                    pokeAutoHide()
                    true
                }
                PlayerRemoteAction.NEXT_EPISODE -> {
                    onNextEpisode()
                    controlsVisible = true
                    pokeAutoHide()
                    true
                }
                PlayerRemoteAction.SHOW_CONTROLS -> {
                    controlsVisible = true
                    pokeAutoHide()
                    true
                }
                PlayerRemoteAction.HIDE_CONTROLS -> {
                    controlsVisible = false
                    true
                }
                PlayerRemoteAction.OPEN_SETTINGS -> {
                    activeSheet = PlayerSheetType.SETTINGS
                    true
                }
                PlayerRemoteAction.OPEN_INFO -> {
                    controlsVisible = false
                    sidePanel = PlayerSidePanelType.INFO
                    true
                }
                PlayerRemoteAction.TOGGLE_SUBTITLES -> {
                    onToggleSubtitlesQuick()
                    pokeAutoHide()
                    true
                }
                PlayerRemoteAction.OPEN_EPISODES -> {
                    controlsVisible = false
                    sidePanel = PlayerSidePanelType.EPISODES
                    true
                }
                PlayerRemoteAction.NONE -> {
                    // Keep controls alive while user navigates buttons with TV D-Pad
                    if (controlsVisible && !hasModal && (
                        keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                            keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                            keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
                            keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                        )
                    ) {
                        pokeAutoHide()
                    }
                    false
                }
            }
        }
        onDispose {
            onRegisterRemoteKeyHandler(null)
            videoLayoutRef?.let(onDetachVideoLayout)
        }
    }

    fun throttledFastSeek(targetMs: Long) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastFastSeekAt >= 100L) {
            lastFastSeekAt = now
            onSeekTo(targetMs, true)
        }
    }

    val gesturesEnabled = !isInPipMode &&
        !isScreenLocked &&
        activeSheet == null &&
        sidePanel == PlayerSidePanelType.NONE &&
        state.errorMessage == null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // 1. Hardware-accelerated LibVLC video + subtitle SurfaceView layout
        AndroidView(
            factory = { ctx ->
                VLCVideoLayout(ctx).also { layout ->
                    videoLayoutRef = layout
                    onAttachVideoLayout(layout)
                }
            },
            update = { layout ->
                if (videoLayoutRef !== layout) {
                    videoLayoutRef = layout
                    onAttachVideoLayout(layout)
                }
            },
            onRelease = { layout ->
                if (videoLayoutRef === layout) {
                    videoLayoutRef = null
                }
                onDetachVideoLayout(layout)
            },
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds(),
        )

        // 2. Unified Gesture Layer
        Box(
            modifier = Modifier
                .fillMaxSize()
                .playerGestures(
                    enabled = gesturesEnabled,
                    getDurationMs = { progressFlow.value.durationMs.takeIf { it > 0L } ?: latestState.durationMs },
                    getCurrentPositionMs = { progressFlow.value.positionMs },
                    isManualZoomEnabled = { latestState.manualZoomEnabled },
                    onSingleTap = {
                        controlsVisible = !controlsVisible
                        if (controlsVisible) pokeAutoHide()
                    },
                    onDoubleTap = { zone ->
                        when (zone) {
                            DoubleTapZone.LEFT -> {
                                onSeekBy(-10_000L)
                                val prev = doubleTapHud?.takeIf { !it.isForward }?.totalSeconds ?: 0
                                doubleTapHud = DoubleTapHud(
                                    isForward = false,
                                    totalSeconds = prev + 10,
                                    nonce = (doubleTapHud?.nonce ?: 0) + 1,
                                )
                            }
                            DoubleTapZone.RIGHT -> {
                                onSeekBy(10_000L)
                                val prev = doubleTapHud?.takeIf { it.isForward }?.totalSeconds ?: 0
                                doubleTapHud = DoubleTapHud(
                                    isForward = true,
                                    totalSeconds = prev + 10,
                                    nonce = (doubleTapHud?.nonce ?: 0) + 1,
                                )
                            }
                            DoubleTapZone.CENTER -> {
                                onTogglePlayPause()
                                controlsVisible = true
                                pokeAutoHide()
                            }
                        }
                    },
                    onLongPressSpeedChange = { active ->
                        if (active) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        onSetTempFastSpeed(active)
                    },
                    onHorizontalScrubStart = { startPos ->
                        scrubHud = HorizontalScrubHud(targetMs = startPos, deltaMs = 0L)
                    },
                    onHorizontalScrubUpdate = { targetMs, deltaMs ->
                        scrubHud = HorizontalScrubHud(targetMs = targetMs, deltaMs = deltaMs)
                        throttledFastSeek(targetMs)
                    },
                    onHorizontalScrubEnd = { finalMs ->
                        scrubHud = null
                        onSeekTo(finalMs, false)
                    },
                    onBrightnessDrag = { delta ->
                        showBrightnessHud = true
                        onBrightnessDelta(delta)
                    },
                    onBrightnessDragEnd = {
                        showBrightnessHud = false
                    },
                    onVolumeDrag = { delta ->
                        showVolumeHud = true
                        onVolumeDelta(delta)
                    },
                    onVolumeDragEnd = {
                        showVolumeHud = false
                    },
                    onPinchZoom = { zoomIn ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectScaleMode(if (zoomIn) VideoScaleMode.FILL else VideoScaleMode.FIT)
                    },
                    onManualPinchStart = {
                        val start = onManualPinchStart()
                        activePinchAutoFillZoom = getAutoFillZoomFactor()
                        wasNearAutoFillOnPinch = VideoZoomMath.isNearAutoFillZoom(start, activePinchAutoFillZoom)
                        wasAtMinOnPinch = start <= 1.01f
                        isPinchingManualZoom = true
                        showManualZoomHud = true
                        start
                    },
                    onManualPinchUpdate = { zoom ->
                        isPinchingManualZoom = true
                        showManualZoomHud = true
                        onManualPinchUpdate(zoom)
                        val nearFill = VideoZoomMath.isNearAutoFillZoom(zoom, activePinchAutoFillZoom)
                        val atMin = zoom <= 1.01f
                        if ((nearFill && !wasNearAutoFillOnPinch) || (atMin && !wasAtMinOnPinch)) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        wasNearAutoFillOnPinch = nearFill
                        wasAtMinOnPinch = atMin
                    },
                    onManualPinchEnd = { zoom ->
                        onManualPinchEnd(zoom)
                        isPinchingManualZoom = false
                        manualZoomHudHideNonce += 1
                    },
                ),
        )

        // 3. Double-tap seek side arc ripple HUD
        doubleTapHud?.let { hud ->
            DoubleTapArcOverlay(
                isForward = hud.isForward,
                seconds = hud.totalSeconds,
            )
        }

        // 4. Temporary 2x speed pill at top (long-press gesture)
        AnimatedVisibility(
            visible = state.isTempFastSpeed && !isInPipMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(top = 14.dp),
        ) {
            Surface(
                color = Color(0xCC141419),
                shape = RoundedCornerShape(24.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FastForward,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.player_speed_2x),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                }
            }
        }

        // 5. Brightness / Volume vertical HUD pill (observes flows in isolation — 0 full-screen recompositions!)
        AnimatedVisibility(
            visible = (showBrightnessHud || showVolumeHud) && !isInPipMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            LevelHudPill(
                isBrightness = showBrightnessHud,
                brightnessFlow = brightnessFlow,
                volumeFlow = volumeFlow,
            )
        }

        // 5b. Manual pinch zoom live HUD pill (observes zoomFactorFlow in isolation — 0 full-screen recompositions!)
        AnimatedVisibility(
            visible = showManualZoomHud && !isInPipMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            ManualZoomHudPill(
                zoomFactorFlow = zoomFactorFlow,
                autoFillZoom = activePinchAutoFillZoom,
            )
        }

        // 6. Horizontal scrub preview HUD
        AnimatedVisibility(
            visible = scrubHud != null && !isInPipMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            scrubHud?.let { hud ->
                ScrubPreviewCard(
                    targetMs = hud.targetMs,
                    durationMs = state.durationMs,
                    deltaMs = hud.deltaMs,
                )
            }
        }

        // 7. Buffering spinner when controls are hidden
        if (state.isBuffering && !controlsVisible && !isInPipMode && state.errorMessage == null) {
            CircularProgressIndicator(
                color = Color(0xFFFF0033),
                strokeWidth = 3.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(44.dp),
            )
        }

        // 8. Authentic plein écran Controls Overlay (hidden while a modal sheet or touch lock is active)
        AnimatedVisibility(
            visible = controlsVisible && !isScreenLocked && !isInPipMode && activeSheet == null && sidePanel == PlayerSidePanelType.NONE && state.errorMessage == null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            PlayerControlsOverlay(
                state = state,
                progressFlow = progressFlow,
                sleepTimerRemainingFlow = sleepTimerRemainingFlow,
                displayTitle = displayTitle,
                isLandscape = isLandscape,
                isTv = isTv,
                playPauseFocusRequester = playPauseFocusRequester,
                metadataMap = metadataMap,
                remoteImageCache = remoteImageCache,
                thumbnailCache = thumbnailCache,
                showRemainingTime = showRemainingTime,
                onToggleRemainingTime = {
                    showRemainingTime = !showRemainingTime
                    pokeAutoHide()
                },
                onBack = onBack,
                onTitleClick = {
                    controlsVisible = false
                    sidePanel = PlayerSidePanelType.INFO
                },
                onTogglePlayPause = {
                    onTogglePlayPause()
                    pokeAutoHide()
                },
                onSeekBy10 = { isForward ->
                    triggerSeekHud(isForward)
                    pokeAutoHide()
                },
                onPreviousEpisode = {
                    onPreviousEpisode()
                    pokeAutoHide()
                },
                onNextEpisode = {
                    onNextEpisode()
                    pokeAutoHide()
                },
                onScrubStart = {
                    isScrubbingBar = true
                },
                onScrubMove = { targetMs ->
                    throttledFastSeek(targetMs)
                },
                onScrubEnd = { targetMs ->
                    isScrubbingBar = false
                    onSeekTo(targetMs, false)
                    pokeAutoHide()
                },
                onToggleSubtitlesQuick = {
                    onToggleSubtitlesQuick()
                    pokeAutoHide()
                },
                onOpenSettings = { activeSheet = PlayerSheetType.SETTINGS },
                onOpenSleepTimer = { activeSheet = PlayerSheetType.SLEEP_TIMER },
                onOpenSpeed = { activeSheet = PlayerSheetType.SPEED },
                onOpenScale = { activeSheet = PlayerSheetType.SCALE },
                onToggleOrientation = {
                    onToggleOrientation()
                    pokeAutoHide()
                },
                onLockScreen = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    isScreenLocked = true
                    controlsVisible = false
                    activeSheet = null
                    sidePanel = PlayerSidePanelType.NONE
                    showUnlockControl = true
                    unlockHideTrigger += 1
                },
                onOpenMoreEpisodes = {
                    controlsVisible = false
                    sidePanel = PlayerSidePanelType.EPISODES
                },
            )
        }

        // 8b. Screen lock touch shield & floating unlock pill (phone/tablet only)
        if (isScreenLocked && !isInPipMode && state.errorMessage == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        showUnlockControl = !showUnlockControl
                        if (showUnlockControl) unlockHideTrigger += 1
                    },
            )
            AnimatedVisibility(
                visible = showUnlockControl,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .safeDrawingPadding()
                    .padding(start = 18.dp),
            ) {
                Surface(
                    color = Color(0xE0141419),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .border(1.dp, Color(0x88FFFFFF), RoundedCornerShape(24.dp))
                        .clip(RoundedCornerShape(24.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            isScreenLocked = false
                            showUnlockControl = false
                            controlsVisible = true
                            pokeAutoHide()
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LockOpen,
                            contentDescription = null,
                            tint = Color(0xFFFF4D63),
                            modifier = Modifier.size(19.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.player_unlock_screen),
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // 9. Right-side sliding panel ("Plus d'épisodes" & "Infos TMDB") — kept composed while !isInPipMode so slide-out animation plays
        if (!isInPipMode) {
            var cachedHistoryMap by remember { mutableStateOf<Map<String, PlaybackRecord>>(emptyMap()) }
            val liveHistoryMap by if (sidePanel == PlayerSidePanelType.EPISODES) {
                historyFlow.collectAsStateWithLifecycle()
            } else {
                remember { mutableStateOf(cachedHistoryMap) }
            }
            if (sidePanel == PlayerSidePanelType.EPISODES) {
                cachedHistoryMap = liveHistoryMap
            }
            PlayerSidePanelOverlay(
                panelType = sidePanel,
                folderName = state.folderName,
                playlist = state.playlist,
                currentIndex = state.currentPlaylistIndex,
                currentMediaKey = state.mediaKey,
                currentRawTitle = state.title,
                metadataMap = metadataMap,
                historyMap = cachedHistoryMap,
                remoteImageCache = remoteImageCache,
                thumbnailCache = thumbnailCache,
                onSelectEpisode = { index ->
                    onSelectEpisodeIndex(index)
                },
                onSwitchPanel = { nextPanel ->
                    sidePanel = nextPanel
                },
                onRefreshTmdb = onRefreshTmdb,
                onClose = {
                    sidePanel = PlayerSidePanelType.NONE
                },
            )
        }

        // 10. Auto-resume banner ("Reprise à 00:42:15  [Recommencer]")
        AnimatedVisibility(
            visible = state.resumedFromMs != null && !isScreenLocked && !isInPipMode && !state.isTempFastSpeed && activeSheet == null && sidePanel == PlayerSidePanelType.NONE,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .safeDrawingPadding()
                .padding(start = 18.dp, bottom = if (controlsVisible) 136.dp else 26.dp),
        ) {
            state.resumedFromMs?.let { resumedMs ->
                Surface(
                    color = Color(0xD9181820),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.player_resumed_at, TimeFormatter.formatDuration(resumedMs)),
                            color = Color.White,
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.player_restart),
                            color = Color(0xFFFF2A3B),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .tvClickable(shape = RoundedCornerShape(8.dp), focusedScale = 1.05f, onClick = onRestart)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }

        // 10b. Smart Chapter Overlay ("Skip intro" + discreet "Next episode" button before end)
        PlayerSmartMarkersOverlay(
            state = state,
            progressFlow = progressFlow,
            controlsVisible = controlsVisible,
            isInPipMode = isInPipMode,
            hasModalOpen = activeSheet != null || sidePanel != PlayerSidePanelType.NONE || isScreenLocked,
            upNextCancelled = upNextCancelled,
            onSkipIntro = onSkipIntro,
            onNextEpisode = onNextEpisode,
            onDismissUpNext = { upNextCancelled = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .safeDrawingPadding(),
        )

        // 11. Up-Next countdown card at episode end (series only + auto-play enabled)
        val showUpNextCard = state.isEnded && state.canAutoPlayNext && !upNextCancelled && !isScreenLocked && !isInPipMode && activeSheet == null && sidePanel == PlayerSidePanelType.NONE
        if (isTv && showUpNextCard) {
            LaunchedEffect(Unit) {
                runCatching { upNextPlayFocusRequester.requestFocus() }
            }
        }
        AnimatedVisibility(
            visible = showUpNextCard,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .safeDrawingPadding()
                .padding(end = 18.dp, bottom = if (controlsVisible) 136.dp else 26.dp),
        ) {
            val nextItem = state.nextPlaylistItem
            if (nextItem != null) {
                val nextMeta = metadataMap[nextItem.mediaKey]
                Surface(
                    color = Color(0xE6141419),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(84.dp)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(8.dp)),
                        ) {
                            SmartMediaImage(
                                remoteUrl = nextMeta?.preferredLandscapeImageUrl,
                                localCacheKey = nextItem.mediaKey,
                                localUri = nextItem.uri,
                                localFilePath = nextItem.filePath,
                                durationMs = nextItem.durationMs,
                                remoteImageCache = remoteImageCache,
                                thumbnailCache = thumbnailCache,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.widthIn(min = 170.dp, max = 230.dp)) {
                            Text(
                                text = stringResource(R.string.player_up_next_in, upNextSecondsLeft),
                                color = Color(0xFFFF4B5C),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = nextMeta?.drawerEpisodeTitle ?: nextItem.title,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.player_play_short),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .focusRequester(upNextPlayFocusRequester)
                                        .tvClickable(shape = RoundedCornerShape(8.dp), focusedScale = 1.05f, onClick = onNextEpisode)
                                        .background(Color(0xFFFF0033))
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                                Text(
                                    text = stringResource(R.string.action_cancel),
                                    color = ZakievColors.TextSecondary,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .tvClickable(shape = RoundedCornerShape(8.dp), focusedScale = 1.05f, onClick = { upNextCancelled = true })
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 12. Status feedback banner
        AnimatedVisibility(
            visible = state.statusBanner != null && !isInPipMode && !state.isTempFastSpeed,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(top = 56.dp),
        ) {
            state.statusBanner?.let { msg ->
                Surface(
                    color = Color(0xCC141419),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Text(
                        text = msg,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }
        }

        // 13. Error overlay
        if (state.errorMessage != null && !isInPipMode) {
            if (isTv) {
                LaunchedEffect(state.errorMessage) {
                    runCatching { errorRetryFocusRequester.requestFocus() }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xDD0A0A0D)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(32.dp),
                ) {
                    Text(
                        text = state.errorMessage,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val retryInteraction = remember { MutableInteractionSource() }
                        val backInteraction = remember { MutableInteractionSource() }
                        Button(
                            onClick = onRetry,
                            interactionSource = retryInteraction,
                            colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                            modifier = Modifier
                                .focusRequester(errorRetryFocusRequester)
                                .tvFocusHighlight(
                                    shape = RoundedCornerShape(20.dp),
                                    focusedScale = 1.06f,
                                    interactionSource = retryInteraction,
                                ),
                        ) {
                            Text(stringResource(R.string.action_retry))
                        }
                        Button(
                            onClick = onBack,
                            interactionSource = backInteraction,
                            colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.SurfaceElevated),
                            modifier = Modifier.tvFocusHighlight(
                                shape = RoundedCornerShape(20.dp),
                                focusedScale = 1.06f,
                                interactionSource = backInteraction,
                            ),
                        ) {
                            Text(stringResource(R.string.action_back))
                        }
                    }
                }
            }
        }

        // 14. Settings / Tracks / Subtitles / Speed / Format / Chapters / Sleep Timer
        PlayerBottomSheetHost(
            activeSheet = activeSheet,
            state = state,
            progressFlow = progressFlow,
            sleepTimerRemainingFlow = sleepTimerRemainingFlow,
            onDismiss = {
                activeSheet = null
                pokeAutoHide()
            },
            onOpenSheet = { activeSheet = it },
            onSelectAudio = onSelectAudioTrack,
            onSelectSubtitle = onSelectSubtitleTrack,
            onPickExternalSubtitle = onPickExternalSubtitle,
            onAdjustSubtitleDelay = onAdjustSubtitleDelay,
            onResetSubtitleDelay = onResetSubtitleDelay,
            onSelectSpeed = onSetSpeed,
            onSelectScaleMode = onSelectScaleMode,
            onToggleManualZoom = onToggleManualZoom,
            onResetManualZoom = onResetManualZoom,
            onSelectChapter = { ch ->
                onSelectChapter(ch)
                pokeAutoHide()
            },
            onToggleAutoPlayNext = onToggleAutoPlayNext,
            onSelectSleepTimer = onSelectSleepTimer,
            onSelectCustomSleepTimer = onSelectCustomSleepTimer,
            onToggleAutoPip = onToggleAutoPip,
            onEnterPip = onEnterPip,
            onEnterBackgroundAudio = onEnterBackgroundAudio,
        )
    }
}

@Composable
private fun PlayerControlsOverlay(
    state: PlayerUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    sleepTimerRemainingFlow: StateFlow<Long?>,
    displayTitle: String,
    isLandscape: Boolean,
    isTv: Boolean,
    playPauseFocusRequester: FocusRequester,
    metadataMap: Map<String, MediaMetadata>,
    remoteImageCache: RemoteImageCache,
    thumbnailCache: VideoThumbnailCache,
    showRemainingTime: Boolean,
    onToggleRemainingTime: () -> Unit,
    onBack: () -> Unit,
    onTitleClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy10: (isForward: Boolean) -> Unit,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onScrubStart: () -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubEnd: (Long) -> Unit,
    onToggleSubtitlesQuick: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenScale: () -> Unit,
    onToggleOrientation: () -> Unit,
    onLockScreen: () -> Unit,
    onOpenMoreEpisodes: () -> Unit,
) {
    val previewItem = state.nextPlaylistItem ?: state.playlist.getOrNull(state.currentPlaylistIndex)
    val previewMeta = previewItem?.let { metadataMap[it.mediaKey] }

    if (isTv) {
        LaunchedEffect(Unit) {
            runCatching { playPauseFocusRequester.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ControlsScrimBrush)
            .safeDrawingPadding()
            .padding(horizontal = if (isTv) 20.dp else 0.dp, vertical = if (isTv) 10.dp else 0.dp),
    ) {
        // TOP BAR — Chevron down + clean title (tappable for TMDB info) + outline [CC] + outline Gear
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvIconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.cd_minimize),
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
            Text(
                text = displayTitle,
                color = Color.White,
                fontSize = if (isTv) 20.sp else 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .tvClickable(
                        shape = RoundedCornerShape(10.dp),
                        focusedScale = 1.01f,
                        onClick = onTitleClick,
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )

            // Active Sleep Timer compact pill in top bar (observes 1 Hz flow in isolation!)
            if (state.sleepTimerOption.isActive) {
                SleepTimerTopPill(
                    option = state.sleepTimerOption,
                    customMinutes = state.sleepTimerCustomMinutes ?: 45,
                    sleepTimerRemainingFlow = sleepTimerRemainingFlow,
                    onClick = onOpenSleepTimer,
                )
            }

            // Crisp outline touch-lock icon next to CC (phone/tablet only)
            if (!isTv) {
                TvIconButton(onClick = onLockScreen) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = stringResource(R.string.player_lock_screen),
                        tint = Color.White,
                        modifier = Modifier.size(23.dp),
                    )
                }
            }

            // Crisp plein écran outline CC icon with active red underline
            val subActive = state.activeSubtitleTrackId != -1
            TvIconButton(onClick = onToggleSubtitlesQuick) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Outlined.ClosedCaption,
                        contentDescription = stringResource(R.string.player_subtitles),
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                    if (subActive) {
                        Box(
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .width(18.dp)
                                .height(2.dp)
                                .background(Color(0xFFFF0033)),
                        )
                    }
                }
            }

            // Crisp plein écran outline Settings gear
            TvIconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.settings_title),
                    tint = Color.White,
                    modifier = Modifier.size(25.dp),
                )
            }
        }

        // CENTER TRANSPORT CONTROLS — Phone: |◀   ▶/||   ▶|  •  TV: |◀  -10s  ▶/||  +10s  ▶|
        Row(
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 32.dp else 52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PreviousTransportButton(
                hasPreviousInPlaylist = state.hasPreviousInPlaylist,
                progressFlow = progressFlow,
                onClick = onPreviousEpisode,
            )

            if (isTv) {
                TvIconButton(
                    onClick = { onSeekBy10(false) },
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay10,
                        contentDescription = stringResource(R.string.cd_rewind_10s),
                        tint = Color.White,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(if (isTv) 76.dp else 64.dp)
                    .focusRequester(playPauseFocusRequester)
                    .tvClickable(
                        shape = CircleShape,
                        focusedScale = 1.12f,
                        focusedTint = Color(0x33FFFFFF),
                        onClick = onTogglePlayPause,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (state.isBuffering) {
                    CircularProgressIndicator(
                        color = Color(0xFFFF0033),
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(38.dp),
                    )
                } else {
                    val icon = when {
                        state.isEnded -> Icons.Rounded.Replay
                        state.isPlaying -> Icons.Rounded.Pause
                        else -> Icons.Rounded.PlayArrow
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = stringResource(R.string.cd_play_pause),
                        tint = Color.White,
                        modifier = Modifier.size(if (isTv) 56.dp else 52.dp),
                    )
                }
            }

            if (isTv) {
                TvIconButton(
                    onClick = { onSeekBy10(true) },
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Forward10,
                        contentDescription = stringResource(R.string.cd_forward_10s),
                        tint = Color.White,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }

            val nextEnabled = state.hasNextInPlaylist
            TvIconButton(
                onClick = onNextEpisode,
                enabled = nextEnabled,
                modifier = Modifier.size(52.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.cd_next),
                    tint = if (nextEnabled) Color.White else Color(0x55FFFFFF),
                    modifier = Modifier.size(36.dp),
                )
            }
        }

        // BOTTOM AREA — Timestamp + Fullscreen/Format above seekbar; clean left + "Plus d'épisodes" below seekbar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            // Isolated high-frequency progress leaf: ONLY this row + seekbar recomposes on TimeChanged!
            PlayerTimeAndSeekBar(
                progressFlow = progressFlow,
                fallbackDurationMs = state.durationMs,
                chapters = state.chapters,
                playbackSpeed = state.playbackSpeed,
                manualZoomFactor = state.manualZoomFactor,
                isLandscape = isLandscape,
                isTv = isTv,
                showRemainingTime = showRemainingTime,
                onToggleRemainingTime = onToggleRemainingTime,
                onOpenSpeed = onOpenSpeed,
                onOpenScale = onOpenScale,
                onToggleOrientation = onToggleOrientation,
                onScrubStart = onScrubStart,
                onScrubMove = onScrubMove,
                onScrubEnd = onScrubEnd,
            )

            // Bottom row: clean empty left + "Plus d'épisodes" with preview thumbnail on the right
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                Row(
                    modifier = Modifier
                        .tvClickable(
                            shape = RoundedCornerShape(10.dp),
                            focusedScale = 1.04f,
                            onClick = onOpenMoreEpisodes,
                        )
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.player_more_episodes),
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .height(32.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .border(1.4.dp, Color.White, RoundedCornerShape(7.dp))
                            .background(Color(0xFF141419)),
                    ) {
                        if (previewItem != null) {
                            SmartMediaImage(
                                remoteUrl = previewMeta?.preferredLandscapeImageUrl,
                                localCacheKey = previewItem.mediaKey,
                                localUri = previewItem.uri,
                                localFilePath = previewItem.filePath,
                                durationMs = previewItem.durationMs,
                                remoteImageCache = remoteImageCache,
                                thumbnailCache = thumbnailCache,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviousTransportButton(
    hasPreviousInPlaylist: Boolean,
    progressFlow: StateFlow<PlaybackProgress>,
    onClick: () -> Unit,
) {
    val pastFiveSeconds by remember(progressFlow) {
        progressFlow.map { it.positionMs > 5_000L }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = progressFlow.value.positionMs > 5_000L)
    val prevEnabled = hasPreviousInPlaylist || pastFiveSeconds
    TvIconButton(
        onClick = onClick,
        enabled = prevEnabled,
        modifier = Modifier.size(52.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.SkipPrevious,
            contentDescription = stringResource(R.string.cd_previous),
            tint = if (prevEnabled) Color.White else Color(0x55FFFFFF),
            modifier = Modifier.size(36.dp),
        )
    }
}

@Composable
private fun SleepTimerTopPill(
    option: SleepTimerOption,
    customMinutes: Int,
    sleepTimerRemainingFlow: StateFlow<Long?>,
    onClick: () -> Unit,
) {
    val remainingMs by sleepTimerRemainingFlow.collectAsStateWithLifecycle()
    Row(
        modifier = Modifier
            .padding(end = 4.dp)
            .tvClickable(
                shape = RoundedCornerShape(14.dp),
                focusedScale = 1.05f,
                onClick = onClick,
            )
            .background(Color(0xCC1B141A))
            .border(1.dp, Color(0x99FF4D63), RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Bedtime,
            contentDescription = stringResource(R.string.sheet_sleep_timer),
            tint = Color(0xFFFF4D63),
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = formatSleepTimerCompactValue(option, customMinutes, remainingMs),
            color = Color.White,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun PlayerTimeAndSeekBar(
    progressFlow: StateFlow<PlaybackProgress>,
    fallbackDurationMs: Long,
    chapters: List<MediaChapter>,
    playbackSpeed: Float,
    manualZoomFactor: Float,
    isLandscape: Boolean,
    isTv: Boolean,
    showRemainingTime: Boolean,
    onToggleRemainingTime: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenScale: () -> Unit,
    onToggleOrientation: () -> Unit,
    onScrubStart: () -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubEnd: (Long) -> Unit,
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    val durationMs = progress.durationMs.takeIf { it > 0L } ?: fallbackDurationMs
    val positionMs = progress.positionMs

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .tvClickable(
                        shape = RoundedCornerShape(8.dp),
                        focusedScale = 1.03f,
                        onClick = onToggleRemainingTime,
                    )
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                val rightTime = if (showRemainingTime && durationMs > 0L) {
                    "-${TimeFormatter.formatDuration((durationMs - positionMs).coerceAtLeast(0L))}"
                } else {
                    TimeFormatter.formatDuration(durationMs)
                }
                Text(
                    text = TimeFormatter.formatDuration(positionMs),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = " / $rightTime",
                    color = Color(0xB3FFFFFF),
                    fontSize = 13.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            if (kotlin.math.abs(playbackSpeed - 1.0f) >= 0.01f) {
                Text(
                    text = formatSpeedLabel(playbackSpeed),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .tvClickable(shape = RoundedCornerShape(10.dp), focusedScale = 1.06f, onClick = onOpenSpeed)
                        .background(Color(0xFFFF0033))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }

            if (manualZoomFactor > 1.01f) {
                Text(
                    text = stringResource(R.string.player_zoom_badge, (manualZoomFactor * 100f).roundToInt()),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .tvClickable(shape = RoundedCornerShape(10.dp), focusedScale = 1.06f, onClick = onOpenScale)
                        .background(Color(0xCC262632))
                        .border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        if (isTv) {
            TvIconButton(
                onClick = onOpenScale,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AspectRatio,
                    contentDescription = stringResource(R.string.player_scale_mode),
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
        } else {
            TvIconButton(
                onClick = onToggleOrientation,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = if (isLandscape) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    contentDescription = stringResource(R.string.cd_fullscreen_rotate),
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }

    PlayerSeekBar(
        positionMs = positionMs,
        durationMs = durationMs,
        chapters = chapters,
        onScrubStart = onScrubStart,
        onScrubMove = onScrubMove,
        onScrubEnd = onScrubEnd,
    )
}

@Composable
private fun DoubleTapArcOverlay(
    isForward: Boolean,
    seconds: Int,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        val alignment = if (isForward) Alignment.CenterEnd else Alignment.CenterStart
        val shape = if (isForward) {
            RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)
        } else {
            RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50)
        }

        Box(
            modifier = Modifier
                .align(alignment)
                .fillMaxWidth(0.38f)
                .fillMaxHeight()
                .clip(shape)
                .background(Color(0x44FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = if (isForward) Icons.Rounded.FastForward else Icons.Rounded.FastRewind,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(34.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (isForward) "+${seconds} s" else "-${seconds} s",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun LevelHudPill(
    isBrightness: Boolean,
    brightnessFlow: StateFlow<Float>,
    volumeFlow: StateFlow<Float>,
) {
    val level by (if (isBrightness) brightnessFlow else volumeFlow).collectAsStateWithLifecycle()
    val clamped = level.coerceIn(0f, 1f)
    val percent = (clamped * 100f).roundToInt()
    val icon = when {
        isBrightness -> Icons.Rounded.Brightness6
        percent == 0 -> Icons.AutoMirrored.Rounded.VolumeOff
        else -> Icons.AutoMirrored.Rounded.VolumeUp
    }

    Surface(
        color = Color(0xCC141419),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .width(110.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0x44FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xFFFF0033)),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "$percent%",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ManualZoomHudPill(
    zoomFactorFlow: StateFlow<Float>,
    autoFillZoom: Float,
) {
    val zoom by zoomFactorFlow.collectAsStateWithLifecycle()
    val percent = (zoom * 100f).roundToInt()
    val progress = ((zoom - VideoZoomMath.MIN_MANUAL_ZOOM) /
        (VideoZoomMath.MAX_MANUAL_ZOOM - VideoZoomMath.MIN_MANUAL_ZOOM)).coerceIn(0f, 1f)
    val subtitle = when {
        zoom <= 1.01f -> stringResource(R.string.scale_fit_label)
        VideoZoomMath.isNearAutoFillZoom(zoom, autoFillZoom) -> stringResource(R.string.player_zoom_fullscreen_4_edges)
        else -> stringResource(R.string.player_manual_zoom)
    }

    Surface(
        color = Color(0xD9141419),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.ZoomIn,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "$percent%",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0x44FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0xFFFF0033)),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = Color(0xFFD0D0DC),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ScrubPreviewCard(
    targetMs: Long,
    durationMs: Long,
    deltaMs: Long,
) {
    Surface(
        color = Color(0xD9141419),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = TimeFormatter.formatDuration(targetMs),
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${TimeFormatter.formatDelta(deltaMs)}  •  ${TimeFormatter.formatDuration(durationMs)}",
                color = if (deltaMs >= 0L) Color(0xFFFF2A3B) else Color(0xFFD0D0DC),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/**
 * Isolated progress observer for smart chapter pills ("Skip intro" and discreet "Next episode"
 * during outro chapter or last ~30s) so TimeChanged ticks never recompose PlayerScreen.
 */
@Composable
private fun PlayerSmartMarkersOverlay(
    state: PlayerUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    controlsVisible: Boolean,
    isInPipMode: Boolean,
    hasModalOpen: Boolean,
    upNextCancelled: Boolean,
    onSkipIntro: () -> Unit,
    onNextEpisode: () -> Unit,
    onDismissUpNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val intro = state.playbackMarkers.introWindow
    val promptStart = state.nextEpisodePromptStartMs
    if ((intro == null && promptStart == null) || isInPipMode || hasModalOpen || state.errorMessage != null || state.isEnded) {
        return
    }

    var introDismissed by remember(state.mediaKey) { mutableStateOf(false) }
    val progress by progressFlow.collectAsStateWithLifecycle()
    val positionMs = progress.positionMs

    val showSkipIntro = intro != null &&
        !introDismissed &&
        positionMs in intro.startMs until intro.endMs

    val showNextEpisodePrompt = !showSkipIntro &&
        state.isSeriesPlaylist &&
        state.hasNextInPlaylist &&
        !upNextCancelled &&
        promptStart != null &&
        positionMs >= promptStart

    val bottomPadding = if (controlsVisible) 136.dp else 26.dp

    Box(modifier = modifier.padding(end = 18.dp, bottom = bottomPadding)) {
        AnimatedVisibility(
            visible = showSkipIntro,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Surface(
                color = Color(0xE014151B),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .border(1.dp, Color(0x99FFFFFF), RoundedCornerShape(12.dp))
                    .tvClickable(
                        shape = RoundedCornerShape(12.dp),
                        focusedScale = 1.05f,
                        onClick = {
                            introDismissed = true
                            onSkipIntro()
                        },
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FastForward,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = stringResource(R.string.player_skip_intro),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showNextEpisodePrompt,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Surface(
                color = Color(0xE614151B),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.border(1.dp, Color(0xCCFF3B1D), RoundedCornerShape(12.dp)),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .tvClickable(
                                shape = RoundedCornerShape(8.dp),
                                focusedScale = 1.04f,
                                onClick = onNextEpisode,
                            )
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = null,
                            tint = Color(0xFFFF4D63),
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.player_next_episode_btn),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    TvIconButton(
                        onClick = onDismissUpNext,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_cancel),
                            tint = ZakievColors.TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}
