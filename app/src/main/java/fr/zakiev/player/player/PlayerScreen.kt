package fr.zakiev.player.player

import android.content.res.Configuration
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.zakiev.player.data.RemoteImageCache
import fr.zakiev.player.data.VideoThumbnailCache
import fr.zakiev.player.engine.PlaybackProgress
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.model.PlaybackRecord
import fr.zakiev.player.model.PlayerUiState
import fr.zakiev.player.model.VideoScaleMode
import fr.zakiev.player.ui.components.SmartMediaImage
import fr.zakiev.player.ui.theme.ZakievColors
import fr.zakiev.player.util.TimeFormatter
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
    metadataMap: Map<String, MediaMetadata>,
    historyFlow: StateFlow<Map<String, PlaybackRecord>>,
    remoteImageCache: RemoteImageCache,
    thumbnailCache: VideoThumbnailCache,
    isInPipMode: Boolean,
    brightnessLevel: Float,
    volumeLevel: Float,
    onAttachVideoLayout: (VLCVideoLayout) -> Unit,
    onDetachVideoLayout: (VLCVideoLayout) -> Unit,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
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
    val latestState by rememberUpdatedState(state)
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val currentMetadata = metadataMap[state.mediaKey]
    val displayTitle = currentMetadata?.playerDisplayTitle ?: state.title

    var controlsVisible by remember { mutableStateOf(true) }
    var isScrubbingBar by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf<PlayerSheetType?>(null) }
    var sidePanel by remember { mutableStateOf(PlayerSidePanelType.NONE) }
    var showRemainingTime by remember { mutableStateOf(false) }
    var hideTrigger by remember { mutableIntStateOf(0) }

    var doubleTapHud by remember { mutableStateOf<DoubleTapHud?>(null) }
    var scrubHud by remember { mutableStateOf<HorizontalScrubHud?>(null) }
    var showBrightnessHud by remember { mutableStateOf(false) }
    var showVolumeHud by remember { mutableStateOf(false) }

    var upNextCancelled by remember(state.mediaKey) { mutableStateOf(false) }
    var upNextSecondsLeft by remember(state.mediaKey, state.isEnded) { mutableIntStateOf(5) }

    var lastFastSeekAt by remember { mutableLongStateOf(0L) }
    var videoLayoutRef by remember { mutableStateOf<VLCVideoLayout?>(null) }

    // Pressing system Back while a side panel is open closes the panel instead of exiting the video
    BackHandler(enabled = sidePanel != PlayerSidePanelType.NONE) {
        sidePanel = PlayerSidePanelType.NONE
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

    // Up-next 5s autoplay countdown when episode ends
    LaunchedEffect(state.isEnded, state.hasNextInPlaylist, upNextCancelled, isInPipMode) {
        if (state.isEnded && state.hasNextInPlaylist && !upNextCancelled && !isInPipMode) {
            upNextSecondsLeft = 5
            while (upNextSecondsLeft > 0) {
                delay(1000L)
                upNextSecondsLeft -= 1
            }
            if (!upNextCancelled && latestState.isEnded && latestState.hasNextInPlaylist) {
                onNextEpisode()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            videoLayoutRef?.let(onDetachVideoLayout)
        }
    }

    fun pokeAutoHide() {
        hideTrigger += 1
    }

    fun throttledFastSeek(targetMs: Long) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastFastSeekAt >= 100L) {
            lastFastSeekAt = now
            onSeekTo(targetMs, true)
        }
    }

    val gesturesEnabled = !isInPipMode &&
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
            modifier = Modifier.fillMaxSize(),
        )

        // 2. Unified Gesture Layer
        Box(
            modifier = Modifier
                .fillMaxSize()
                .playerGestures(
                    enabled = gesturesEnabled,
                    getDurationMs = { progressFlow.value.durationMs.takeIf { it > 0L } ?: latestState.durationMs },
                    getCurrentPositionMs = { progressFlow.value.positionMs },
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
                        text = "Vitesse 2x",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                }
            }
        }

        // 5. Brightness / Volume vertical HUD pill
        AnimatedVisibility(
            visible = (showBrightnessHud || showVolumeHud) && !isInPipMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            val isBrightness = showBrightnessHud
            val level = if (isBrightness) brightnessLevel else volumeLevel
            LevelHudPill(
                isBrightness = isBrightness,
                level = level,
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

        // 8. Authentic plein écran Controls Overlay
        AnimatedVisibility(
            visible = controlsVisible && !isInPipMode && sidePanel == PlayerSidePanelType.NONE && state.errorMessage == null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            PlayerControlsOverlay(
                state = state,
                progressFlow = progressFlow,
                displayTitle = displayTitle,
                isLandscape = isLandscape,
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
                onOpenSpeed = { activeSheet = PlayerSheetType.SPEED },
                onToggleOrientation = {
                    onToggleOrientation()
                    pokeAutoHide()
                },
                onOpenMoreEpisodes = {
                    controlsVisible = false
                    sidePanel = PlayerSidePanelType.EPISODES
                },
            )
        }

        // 9. Right-side sliding panel ("Plus d'épisodes" & "Infos TMDB") — playback continues!
        if (!isInPipMode && sidePanel != PlayerSidePanelType.NONE) {
            val panelHistoryMap by if (sidePanel == PlayerSidePanelType.EPISODES) {
                historyFlow.collectAsStateWithLifecycle()
            } else {
                remember { mutableStateOf(emptyMap()) }
            }
            PlayerSidePanelOverlay(
                panelType = sidePanel,
                folderName = state.folderName,
                playlist = state.playlist,
                currentIndex = state.currentPlaylistIndex,
                currentMediaKey = state.mediaKey,
                currentRawTitle = state.title,
                metadataMap = metadataMap,
                historyMap = panelHistoryMap,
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
            visible = state.resumedFromMs != null && !isInPipMode && !state.isTempFastSpeed && sidePanel == PlayerSidePanelType.NONE,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .safeDrawingPadding()
                .padding(start = 18.dp, bottom = 78.dp),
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
                            text = "Reprise à ${TimeFormatter.formatDuration(resumedMs)}",
                            color = Color.White,
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Recommencer",
                            color = Color(0xFFFF2A3B),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable(onClick = onRestart),
                        )
                    }
                }
            }
        }

        // 11. Up-Next countdown card at episode end
        AnimatedVisibility(
            visible = state.isEnded && state.hasNextInPlaylist && !upNextCancelled && !isInPipMode && sidePanel == PlayerSidePanelType.NONE,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .safeDrawingPadding()
                .padding(end = 18.dp, bottom = 78.dp),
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
                        Column(modifier = Modifier.width(170.dp)) {
                            Text(
                                text = "Suivant dans ${upNextSecondsLeft}s",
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
                                    text = "Lire",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFFFF0033))
                                        .clickable { onNextEpisode() }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                                Text(
                                    text = "Annuler",
                                    color = ZakievColors.TextSecondary,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .clickable { upNextCancelled = true }
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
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
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                        ) {
                            Text("Réessayer")
                        }
                        Button(
                            onClick = onBack,
                            colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.SurfaceElevated),
                        ) {
                            Text("Retour")
                        }
                    }
                }
            }
        }

        // 14. Settings / Tracks / Subtitles / Speed / Format Bottom Sheets
        PlayerBottomSheetHost(
            activeSheet = activeSheet,
            state = state,
            currentMetadata = currentMetadata,
            onDismiss = {
                activeSheet = null
                pokeAutoHide()
            },
            onOpenSheet = { activeSheet = it },
            onOpenMediaInfoPanel = {
                controlsVisible = false
                sidePanel = PlayerSidePanelType.INFO
            },
            onSelectAudio = onSelectAudioTrack,
            onSelectSubtitle = onSelectSubtitleTrack,
            onPickExternalSubtitle = onPickExternalSubtitle,
            onAdjustSubtitleDelay = onAdjustSubtitleDelay,
            onResetSubtitleDelay = onResetSubtitleDelay,
            onSelectSpeed = onSetSpeed,
            onSelectScaleMode = onSelectScaleMode,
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
    displayTitle: String,
    isLandscape: Boolean,
    metadataMap: Map<String, MediaMetadata>,
    remoteImageCache: RemoteImageCache,
    thumbnailCache: VideoThumbnailCache,
    showRemainingTime: Boolean,
    onToggleRemainingTime: () -> Unit,
    onBack: () -> Unit,
    onTitleClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onScrubStart: () -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubEnd: (Long) -> Unit,
    onToggleSubtitlesQuick: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSpeed: () -> Unit,
    onToggleOrientation: () -> Unit,
    onOpenMoreEpisodes: () -> Unit,
) {
    val previewItem = state.nextPlaylistItem ?: state.playlist.getOrNull(state.currentPlaylistIndex)
    val previewMeta = previewItem?.let { metadataMap[it.mediaKey] }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ControlsScrimBrush)
            .safeDrawingPadding(),
    ) {
        // TOP BAR — Chevron down + clean title (tappable for TMDB info) + outline [CC] + outline Gear
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Réduire",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
            Text(
                text = displayTitle,
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onTitleClick,
                    )
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )

            // Crisp plein écran outline CC icon with active red underline
            val subActive = state.activeSubtitleTrackId != -1
            IconButton(onClick = onToggleSubtitlesQuick) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Outlined.ClosedCaption,
                        contentDescription = "Sous-titres",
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
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = "Paramètres",
                    tint = Color.White,
                    modifier = Modifier.size(25.dp),
                )
            }
        }

        // CENTER TRANSPORT CONTROLS — Clean floating icons (no heavy circular backdrops): |◀   ▶/||   ▶|
        Row(
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PreviousTransportButton(
                hasPreviousInPlaylist = state.hasPreviousInPlaylist,
                progressFlow = progressFlow,
                onClick = onPreviousEpisode,
            )

            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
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
                        contentDescription = "Lecture / Pause",
                        tint = Color.White,
                        modifier = Modifier.size(52.dp),
                    )
                }
            }

            val nextEnabled = state.hasNextInPlaylist
            IconButton(
                onClick = onNextEpisode,
                enabled = nextEnabled,
                modifier = Modifier.size(52.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Suivant",
                    tint = if (nextEnabled) Color.White else Color(0x55FFFFFF),
                    modifier = Modifier.size(36.dp),
                )
            }
        }

        // BOTTOM AREA — Timestamp + Fullscreen above seekbar; clean left + "Plus d'épisodes" below seekbar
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
                playbackSpeed = state.playbackSpeed,
                isLandscape = isLandscape,
                showRemainingTime = showRemainingTime,
                onToggleRemainingTime = onToggleRemainingTime,
                onOpenSpeed = onOpenSpeed,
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
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenMoreEpisodes)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Plus d'épisodes",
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
    IconButton(
        onClick = onClick,
        enabled = prevEnabled,
        modifier = Modifier.size(52.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.SkipPrevious,
            contentDescription = "Précédent",
            tint = if (prevEnabled) Color.White else Color(0x55FFFFFF),
            modifier = Modifier.size(36.dp),
        )
    }
}

@Composable
private fun PlayerTimeAndSeekBar(
    progressFlow: StateFlow<PlaybackProgress>,
    fallbackDurationMs: Long,
    playbackSpeed: Float,
    isLandscape: Boolean,
    showRemainingTime: Boolean,
    onToggleRemainingTime: () -> Unit,
    onOpenSpeed: () -> Unit,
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
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable(onClick = onToggleRemainingTime),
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
                )
                Text(
                    text = " / $rightTime",
                    color = Color(0xB3FFFFFF),
                    fontSize = 13.sp,
                )
            }

            if (kotlin.math.abs(playbackSpeed - 1.0f) >= 0.01f) {
                Text(
                    text = formatSpeedLabel(playbackSpeed),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFFF0033))
                        .clickable(onClick = onOpenSpeed)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }

        IconButton(
            onClick = onToggleOrientation,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = if (isLandscape) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                contentDescription = "Plein écran / Pivoter",
                tint = Color.White,
                modifier = Modifier.size(24.dp),
            )
        }
    }

    PlayerSeekBar(
        positionMs = positionMs,
        durationMs = durationMs,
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
    level: Float,
) {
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
