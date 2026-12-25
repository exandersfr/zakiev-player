package fr.zakiev.player.player

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.zakiev.player.R
import fr.zakiev.player.engine.PlaybackProgress
import fr.zakiev.player.model.PlayerUiState
import fr.zakiev.player.model.SleepTimerOption
import fr.zakiev.player.model.TrackOption
import fr.zakiev.player.model.VideoScaleMode
import fr.zakiev.player.ui.theme.ZakievColors
import fr.zakiev.player.ui.tv.LocalIsTv
import fr.zakiev.player.ui.tv.TvIconButton
import fr.zakiev.player.ui.tv.tvClickable
import fr.zakiev.player.ui.tv.tvFocusHighlight
import fr.zakiev.player.util.MediaChapter
import fr.zakiev.player.util.TimeFormatter
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class PlayerSheetType {
    SETTINGS,
    AUDIO,
    SUBTITLES,
    SPEED,
    SCALE,
    CHAPTERS,
    SLEEP_TIMER,
}

private val SPEED_OPTIONS = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
private val ActiveValueAccent = Color(0xFFFF4D63)
private val DrawerSurfaceColor = Color(0xF214151B)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerBottomSheetHost(
    activeSheet: PlayerSheetType?,
    state: PlayerUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    sleepTimerRemainingFlow: StateFlow<Long?>,
    onDismiss: () -> Unit,
    onOpenSheet: (PlayerSheetType) -> Unit,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int) -> Unit,
    onPickExternalSubtitle: () -> Unit,
    onAdjustSubtitleDelay: (Long) -> Unit,
    onResetSubtitleDelay: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectScaleMode: (VideoScaleMode) -> Unit,
    onToggleManualZoom: (Boolean) -> Unit,
    onResetManualZoom: () -> Unit,
    onSelectChapter: (MediaChapter) -> Unit,
    onToggleAutoPlayNext: (Boolean) -> Unit,
    onSelectSleepTimer: (SleepTimerOption) -> Unit,
    onSelectCustomSleepTimer: (Int) -> Unit,
    onToggleAutoPip: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
    onEnterBackgroundAudio: () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val isTv = LocalIsTv.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
        configuration.screenWidthDp > configuration.screenHeightDp

    // Preserve last rendered sheet during landscape exit slide animation
    var renderedSheet by remember { mutableStateOf(activeSheet ?: PlayerSheetType.SETTINGS) }
    val drawerFocusRequester = remember { FocusRequester() }
    LaunchedEffect(activeSheet) {
        if (activeSheet != null) {
            renderedSheet = activeSheet
            if (isTv && isLandscape) {
                runCatching { drawerFocusRequester.requestFocus() }
            }
        }
    }

    if (isLandscape) {
        BackHandler(enabled = activeSheet != null) {
            if (activeSheet != null && activeSheet != PlayerSheetType.SETTINGS) {
                onOpenSheet(PlayerSheetType.SETTINGS)
            } else {
                onDismiss()
            }
        }

        val drawerWidthDp = minOf(322f, configuration.screenWidthDp * 0.44f).coerceAtLeast(268f).dp

        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = activeSheet != null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x52000000))
                        .pointerInput(Unit) {
                            detectTapGestures { onDismiss() }
                        }
                )
            }

            AnimatedVisibility(
                visible = activeSheet != null,
                enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End
                        )
                    )
                    .padding(end = 10.dp, top = 8.dp, bottom = 8.dp),
            ) {
                Column(
                    modifier = Modifier
                        .width(drawerWidthDp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .background(DrawerSurfaceColor)
                        .border(1.dp, ZakievColors.Divider.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
                        .pointerInput(Unit) {
                            detectTapGestures { /* Consume taps inside drawer without stealing D-Pad focus */ }
                        }
                        .padding(bottom = 10.dp),
                ) {
                    PlayerSheetContentRouter(
                        sheet = renderedSheet,
                        state = state,
                        progressFlow = progressFlow,
                        sleepTimerRemainingFlow = sleepTimerRemainingFlow,
                        headerFocusRequester = if (isTv) drawerFocusRequester else null,
                        onDismiss = onDismiss,
                        onOpenSheet = onOpenSheet,
                        onSelectAudio = onSelectAudio,
                        onSelectSubtitle = onSelectSubtitle,
                        onPickExternalSubtitle = onPickExternalSubtitle,
                        onAdjustSubtitleDelay = onAdjustSubtitleDelay,
                        onResetSubtitleDelay = onResetSubtitleDelay,
                        onSelectSpeed = onSelectSpeed,
                        onSelectScaleMode = onSelectScaleMode,
                        onToggleManualZoom = onToggleManualZoom,
                        onResetManualZoom = onResetManualZoom,
                        onSelectChapter = onSelectChapter,
                        onToggleAutoPlayNext = onToggleAutoPlayNext,
                        onSelectSleepTimer = onSelectSleepTimer,
                        onSelectCustomSleepTimer = onSelectCustomSleepTimer,
                        onToggleAutoPip = onToggleAutoPip,
                        onEnterPip = onEnterPip,
                        onEnterBackgroundAudio = onEnterBackgroundAudio,
                    )
                }
            }
        }
        return
    }

    if (activeSheet == null) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF14151B),
        contentColor = ZakievColors.TextPrimary,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 4.dp, bottom = 14.dp),
        ) {
            PlayerSheetContentRouter(
                sheet = activeSheet,
                state = state,
                progressFlow = progressFlow,
                sleepTimerRemainingFlow = sleepTimerRemainingFlow,
                headerFocusRequester = null,
                onDismiss = onDismiss,
                onOpenSheet = onOpenSheet,
                onSelectAudio = onSelectAudio,
                onSelectSubtitle = onSelectSubtitle,
                onPickExternalSubtitle = onPickExternalSubtitle,
                onAdjustSubtitleDelay = onAdjustSubtitleDelay,
                onResetSubtitleDelay = onResetSubtitleDelay,
                onSelectSpeed = onSelectSpeed,
                onSelectScaleMode = onSelectScaleMode,
                onToggleManualZoom = onToggleManualZoom,
                onResetManualZoom = onResetManualZoom,
                onSelectChapter = onSelectChapter,
                onToggleAutoPlayNext = onToggleAutoPlayNext,
                onSelectSleepTimer = onSelectSleepTimer,
                onSelectCustomSleepTimer = onSelectCustomSleepTimer,
                onToggleAutoPip = onToggleAutoPip,
                onEnterPip = onEnterPip,
                onEnterBackgroundAudio = onEnterBackgroundAudio,
            )
        }
    }
}

@Composable
private fun PlayerSheetContentRouter(
    sheet: PlayerSheetType,
    state: PlayerUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    sleepTimerRemainingFlow: StateFlow<Long?>,
    headerFocusRequester: FocusRequester?,
    onDismiss: () -> Unit,
    onOpenSheet: (PlayerSheetType) -> Unit,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int) -> Unit,
    onPickExternalSubtitle: () -> Unit,
    onAdjustSubtitleDelay: (Long) -> Unit,
    onResetSubtitleDelay: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectScaleMode: (VideoScaleMode) -> Unit,
    onToggleManualZoom: (Boolean) -> Unit,
    onResetManualZoom: () -> Unit,
    onSelectChapter: (MediaChapter) -> Unit,
    onToggleAutoPlayNext: (Boolean) -> Unit,
    onSelectSleepTimer: (SleepTimerOption) -> Unit,
    onSelectCustomSleepTimer: (Int) -> Unit,
    onToggleAutoPip: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
    onEnterBackgroundAudio: () -> Unit,
) {
    val goBackToSettings = { onOpenSheet(PlayerSheetType.SETTINGS) }

    when (sheet) {
        PlayerSheetType.SETTINGS -> SettingsMenuContent(
            state = state,
            sleepTimerRemainingFlow = sleepTimerRemainingFlow,
            headerFocusRequester = headerFocusRequester,
            onOpenSheet = onOpenSheet,
            onToggleAutoPlayNext = onToggleAutoPlayNext,
            onToggleAutoPip = onToggleAutoPip,
            onEnterPip = {
                onDismiss()
                onEnterPip()
            },
            onEnterBackgroundAudio = {
                onDismiss()
                onEnterBackgroundAudio()
            },
            onClose = onDismiss,
        )

        PlayerSheetType.AUDIO -> TrackListContent(
            title = stringResource(R.string.sheet_audio_tracks),
            emptyMessage = stringResource(R.string.sheet_no_extra_audio),
            tracks = state.audioTracks,
            headerFocusRequester = headerFocusRequester,
            onBack = goBackToSettings,
            onClose = onDismiss,
            onSelect = {
                onSelectAudio(it)
                onDismiss()
            },
        )

        PlayerSheetType.SUBTITLES -> SubtitlesSheetContent(
            tracks = state.subtitleTracks,
            subtitleDelayMs = state.subtitleDelayMs,
            headerFocusRequester = headerFocusRequester,
            onBack = goBackToSettings,
            onClose = onDismiss,
            onSelect = {
                onSelectSubtitle(it)
                onDismiss()
            },
            onPickExternal = {
                onDismiss()
                onPickExternalSubtitle()
            },
            onAdjustDelay = onAdjustSubtitleDelay,
            onResetDelay = onResetSubtitleDelay,
        )

        PlayerSheetType.SPEED -> SpeedSheetContent(
            currentSpeed = state.playbackSpeed,
            headerFocusRequester = headerFocusRequester,
            onBack = goBackToSettings,
            onClose = onDismiss,
            onSelect = {
                onSelectSpeed(it)
                onDismiss()
            },
        )

        PlayerSheetType.SCALE -> ScaleModeSheetContent(
            currentMode = state.scaleMode,
            manualZoomEnabled = state.manualZoomEnabled,
            manualZoomFactor = state.manualZoomFactor,
            headerFocusRequester = headerFocusRequester,
            onBack = goBackToSettings,
            onClose = onDismiss,
            onToggleManualZoom = onToggleManualZoom,
            onResetManualZoom = {
                onResetManualZoom()
                onDismiss()
            },
            onSelect = {
                onSelectScaleMode(it)
                onDismiss()
            },
        )

        PlayerSheetType.CHAPTERS -> ChaptersSheetContent(
            chapters = state.chapters,
            progressFlow = progressFlow,
            headerFocusRequester = headerFocusRequester,
            onBack = goBackToSettings,
            onClose = onDismiss,
            onSelect = { chapter ->
                onSelectChapter(chapter)
                onDismiss()
            },
        )

        PlayerSheetType.SLEEP_TIMER -> SleepTimerSheetContent(
            currentOption = state.sleepTimerOption,
            currentCustomMinutes = state.sleepTimerCustomMinutes ?: 45,
            sleepTimerRemainingFlow = sleepTimerRemainingFlow,
            headerFocusRequester = headerFocusRequester,
            onBack = goBackToSettings,
            onClose = onDismiss,
            onSelect = {
                onSelectSleepTimer(it)
                onDismiss()
            },
            onSelectCustom = { mins ->
                onSelectCustomSleepTimer(mins)
                onDismiss()
            },
        )
    }
}

@Composable
private fun SettingsMenuContent(
    state: PlayerUiState,
    sleepTimerRemainingFlow: StateFlow<Long?>,
    headerFocusRequester: FocusRequester?,
    onOpenSheet: (PlayerSheetType) -> Unit,
    onToggleAutoPlayNext: (Boolean) -> Unit,
    onToggleAutoPip: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
    onEnterBackgroundAudio: () -> Unit,
    onClose: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val sleepRemainingMs by sleepTimerRemainingFlow.collectAsStateWithLifecycle()
    val activeAudioName = state.audioTracks.firstOrNull { it.isSelected }?.name
        ?: stringResource(R.string.sheet_default)

    val subActive = state.activeSubtitleTrackId != -1
    val rawSubName = state.subtitleTracks.firstOrNull { it.isSelected }?.name
        ?: stringResource(R.string.track_disabled)
    val subValue = if (state.subtitleDelayMs != 0L) {
        val sign = if (state.subtitleDelayMs > 0L) "+" else ""
        "$rawSubName ($sign${state.subtitleDelayMs}ms)"
    } else {
        rawSubName
    }

    val isCustomSpeed = abs(state.playbackSpeed - 1.0f) >= 0.01f
    val isCustomScale = state.manualZoomFactor > 1.01f || state.scaleMode != VideoScaleMode.FIT
    val formatValue = if (state.manualZoomFactor > 1.01f) {
        stringResource(R.string.sheet_manual_zoom_percent, (state.manualZoomFactor * 100f).roundToInt())
    } else {
        stringResource(state.scaleMode.labelRes)
    }

    val sleepValue = formatSleepTimerCompactValue(
        option = state.sleepTimerOption,
        customMinutes = state.sleepTimerCustomMinutes ?: 45,
        remainingMs = sleepRemainingMs,
    )

    SheetHeader(
        title = stringResource(R.string.settings_title),
        onBack = null,
        onClose = onClose,
        focusRequester = headerFocusRequester,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = 2.dp),
    ) {
        CompactSettingsRow(
            icon = Icons.Rounded.Audiotrack,
            label = stringResource(R.string.sheet_audio_track),
            value = activeAudioName,
            highlightValue = false,
            onClick = { onOpenSheet(PlayerSheetType.AUDIO) },
        )
        CompactSettingsRow(
            icon = Icons.Rounded.ClosedCaption,
            label = stringResource(R.string.player_subtitles),
            value = subValue,
            highlightValue = subActive || state.subtitleDelayMs != 0L,
            onClick = { onOpenSheet(PlayerSheetType.SUBTITLES) },
        )
        CompactSettingsRow(
            icon = Icons.Rounded.Speed,
            label = stringResource(R.string.sheet_playback_speed),
            value = formatSpeedLabel(state.playbackSpeed),
            highlightValue = isCustomSpeed,
            onClick = { onOpenSheet(PlayerSheetType.SPEED) },
        )
        CompactSettingsRow(
            icon = Icons.Rounded.AspectRatio,
            label = stringResource(R.string.sheet_format_and_zoom),
            value = formatValue,
            highlightValue = isCustomScale,
            onClick = { onOpenSheet(PlayerSheetType.SCALE) },
        )
        if (state.chapters.isNotEmpty()) {
            CompactSettingsRow(
                icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                label = stringResource(R.string.sheet_chapters),
                value = stringResource(R.string.sheet_chapters_count, state.chapters.size),
                highlightValue = false,
                onClick = { onOpenSheet(PlayerSheetType.CHAPTERS) },
            )
        }
        CompactSettingsRow(
            icon = Icons.Rounded.Bedtime,
            label = stringResource(R.string.sheet_sleep_timer),
            value = sleepValue,
            highlightValue = state.sleepTimerOption.isActive,
            onClick = { onOpenSheet(PlayerSheetType.SLEEP_TIMER) },
        )
        CompactSwitchRow(
            icon = Icons.Rounded.SkipNext,
            label = stringResource(R.string.sheet_auto_next_episode),
            checked = state.autoPlayNextEpisode,
            onCheckedChange = onToggleAutoPlayNext,
        )

        if (!isTv) {
            HorizontalDivider(
                color = ZakievColors.Divider.copy(alpha = 0.75f),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickActionTile(
                    icon = Icons.Rounded.PictureInPictureAlt,
                    label = stringResource(R.string.sheet_pip_short),
                    onClick = onEnterPip,
                    modifier = Modifier.weight(1f),
                )
                QuickActionTile(
                    icon = Icons.Rounded.Headphones,
                    label = stringResource(R.string.sheet_bg_audio_short),
                    onClick = onEnterBackgroundAudio,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(2.dp))
            CompactSwitchRow(
                icon = Icons.Rounded.PictureInPictureAlt,
                label = stringResource(R.string.sheet_auto_pip_compact),
                checked = state.autoPipEnabled,
                onCheckedChange = onToggleAutoPip,
            )
        }
    }
}

@Composable
private fun CompactSettingsRow(
    icon: ImageVector,
    label: String,
    value: String,
    highlightValue: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvClickable(
                shape = RoundedCornerShape(10.dp),
                focusedScale = 1.0f,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (highlightValue) ActiveValueAccent else ZakievColors.TextSecondary,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(11.dp))
        Text(
            text = label,
            color = ZakievColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            color = if (highlightValue) ActiveValueAccent else ZakievColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = if (highlightValue) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 135.dp),
        )
        Spacer(Modifier.width(2.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = ZakievColors.TextMuted,
            modifier = Modifier.size(17.dp),
        )
    }
}

@Composable
private fun CompactSwitchRow(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvClickable(
                shape = RoundedCornerShape(10.dp),
                focusedScale = 1.0f,
                onClick = { onCheckedChange(!checked) },
            )
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) ActiveValueAccent else ZakievColors.TextSecondary,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(11.dp))
        Text(
            text = label,
            color = ZakievColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.scale(0.82f),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = ZakievColors.Accent,
            ),
        )
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .tvClickable(
                shape = RoundedCornerShape(10.dp),
                focusedScale = 1.02f,
                onClick = onClick,
            )
            .background(ZakievColors.SurfaceElevated)
            .border(1.dp, ZakievColors.Divider.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = ZakievColors.TextPrimary,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = ZakievColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TrackListContent(
    title: String,
    emptyMessage: String,
    tracks: List<TrackOption>,
    headerFocusRequester: FocusRequester?,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    SheetHeader(title = title, onBack = onBack, onClose = onClose, focusRequester = headerFocusRequester)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = 2.dp),
    ) {
        if (tracks.isEmpty()) {
            Text(
                text = emptyMessage,
                color = ZakievColors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            )
        } else {
            val externalBadge = stringResource(R.string.badge_external)
            tracks.forEach { track ->
                SelectableOptionRow(
                    label = track.name,
                    badge = if (track.isExternal) externalBadge else null,
                    selected = track.isSelected,
                    onClick = { onSelect(track.id) },
                )
            }
        }
    }
}

@Composable
private fun SubtitlesSheetContent(
    tracks: List<TrackOption>,
    subtitleDelayMs: Long,
    headerFocusRequester: FocusRequester?,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onSelect: (Int) -> Unit,
    onPickExternal: () -> Unit,
    onAdjustDelay: (Long) -> Unit,
    onResetDelay: () -> Unit,
) {
    SheetHeader(
        title = stringResource(R.string.player_subtitles),
        onBack = onBack,
        onClose = onClose,
        focusRequester = headerFocusRequester,
    )
    val externalBadge = stringResource(R.string.badge_external)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = 2.dp),
    ) {
        tracks.forEach { track ->
            SelectableOptionRow(
                label = track.name,
                badge = if (track.isExternal) externalBadge else null,
                selected = track.isSelected,
                onClick = { onSelect(track.id) },
            )
        }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onPickExternal,
            colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.SurfaceElevated),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = ZakievColors.Accent,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = stringResource(R.string.sheet_load_sub_file),
                color = ZakievColors.TextPrimary,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(
            color = ZakievColors.Divider.copy(alpha = 0.75f),
            modifier = Modifier.padding(horizontal = 14.dp),
        )
        Spacer(Modifier.height(9.dp))

        Column(modifier = Modifier.padding(horizontal = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.sheet_sub_sync),
                    color = ZakievColors.TextSecondary,
                    fontSize = 12.sp,
                )
                val delayText = when {
                    subtitleDelayMs == 0L -> "0 ms"
                    subtitleDelayMs > 0L -> "+$subtitleDelayMs ms"
                    else -> "$subtitleDelayMs ms"
                }
                Text(
                    text = delayText,
                    color = if (subtitleDelayMs == 0L) ZakievColors.TextPrimary else ActiveValueAccent,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                )
            }
            Spacer(Modifier.height(7.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                DelayChip("-500", Modifier.weight(1f)) { onAdjustDelay(-500L) }
                DelayChip("-100", Modifier.weight(1f)) { onAdjustDelay(-100L) }
                DelayChip("0", Modifier.weight(0.75f), onClick = onResetDelay)
                DelayChip("+100", Modifier.weight(1f)) { onAdjustDelay(100L) }
                DelayChip("+500", Modifier.weight(1f)) { onAdjustDelay(500L) }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun DelayChip(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .height(32.dp)
            .tvFocusHighlight(
                shape = RoundedCornerShape(9.dp),
                borderWidth = 2.dp,
                focusedScale = 1.05f,
                interactionSource = interactionSource,
            ),
        contentPadding = PaddingValues(horizontal = 3.dp),
        shape = RoundedCornerShape(9.dp),
    ) {
        Text(label, color = ZakievColors.TextPrimary, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun SpeedSheetContent(
    currentSpeed: Float,
    headerFocusRequester: FocusRequester?,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onSelect: (Float) -> Unit,
) {
    SheetHeader(
        title = stringResource(R.string.sheet_playback_speed),
        onBack = onBack,
        onClose = onClose,
        focusRequester = headerFocusRequester,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SPEED_OPTIONS.chunked(4).forEach { rowSpeeds ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowSpeeds.forEach { speed ->
                    val isSelected = abs(currentSpeed - speed) < 0.01f
                    val pillText = if (abs(speed - 1.0f) < 0.01f) {
                        "1x"
                    } else {
                        val t = String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
                        "${t}x"
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .tvClickable(
                                shape = RoundedCornerShape(10.dp),
                                focusedScale = 1.04f,
                                onClick = { onSelect(speed) },
                            )
                            .background(
                                if (isSelected) ZakievColors.Accent else ZakievColors.SurfaceElevated
                            )
                            .border(
                                width = 1.dp,
                                color = if (isSelected) ZakievColors.Accent else ZakievColors.Divider,
                                shape = RoundedCornerShape(10.dp),
                            )
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = pillText,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualZoomToggleRow(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvClickable(
                shape = RoundedCornerShape(10.dp),
                focusedScale = 1.0f,
                onClick = { onToggle(!enabled) },
            )
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.ZoomIn,
            contentDescription = null,
            tint = if (enabled) ActiveValueAccent else ZakievColors.TextSecondary,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.sheet_manual_zoom_pinch),
                color = ZakievColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(if (enabled) R.string.sheet_manual_zoom_on else R.string.sheet_manual_zoom_off),
                color = ZakievColors.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 14.sp,
            )
        }
        Spacer(Modifier.width(6.dp))
        Switch(
            checked = enabled,
            onCheckedChange = null,
            modifier = Modifier.scale(0.82f),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = ZakievColors.Accent,
            ),
        )
    }
}

@Composable
private fun ScaleModeSheetContent(
    currentMode: VideoScaleMode,
    manualZoomEnabled: Boolean,
    manualZoomFactor: Float,
    headerFocusRequester: FocusRequester?,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onToggleManualZoom: (Boolean) -> Unit,
    onResetManualZoom: () -> Unit,
    onSelect: (VideoScaleMode) -> Unit,
) {
    val isTv = LocalIsTv.current
    val isManualZoomActive = manualZoomFactor > 1.01f
    SheetHeader(
        title = stringResource(R.string.sheet_format_and_zoom),
        onBack = onBack,
        onClose = onClose,
        focusRequester = headerFocusRequester,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = 2.dp),
    ) {
        if (!isTv) {
            ManualZoomToggleRow(
                enabled = manualZoomEnabled,
                onToggle = onToggleManualZoom,
            )
            if (isManualZoomActive) {
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onResetManualZoom,
                    colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.SurfaceElevated),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay,
                        contentDescription = null,
                        tint = ZakievColors.Accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = stringResource(R.string.sheet_reset_zoom, (manualZoomFactor * 100f).roundToInt()),
                        color = ZakievColors.TextPrimary,
                        fontSize = 12.5.sp,
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
            HorizontalDivider(
                color = ZakievColors.Divider.copy(alpha = 0.75f),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            )
        }
        VideoScaleMode.entries.forEach { mode ->
            SelectableOptionRow(
                label = stringResource(mode.labelRes),
                subtitle = stringResource(mode.subtitleRes),
                badge = null,
                selected = !isManualZoomActive && currentMode == mode,
                onClick = { onSelect(mode) },
            )
        }
    }
}

@Composable
private fun ChaptersSheetContent(
    chapters: List<MediaChapter>,
    progressFlow: StateFlow<PlaybackProgress>,
    headerFocusRequester: FocusRequester?,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onSelect: (MediaChapter) -> Unit,
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    val activeIdx = chapters.indexOfLast { it.startMs <= progress.positionMs }
        .takeIf { it >= 0 } ?: 0

    SheetHeader(
        title = stringResource(R.string.sheet_chapters),
        onBack = onBack,
        onClose = onClose,
        focusRequester = headerFocusRequester,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = 2.dp),
    ) {
        if (chapters.isEmpty()) {
            Text(
                text = stringResource(R.string.sheet_no_chapters),
                color = ZakievColors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            )
        } else {
            chapters.forEachIndexed { idx, chapter ->
                SelectableOptionRow(
                    label = chapter.name,
                    badge = TimeFormatter.formatDuration(chapter.startMs),
                    selected = idx == activeIdx,
                    onClick = { onSelect(chapter) },
                )
            }
        }
    }
}

@Composable
private fun SleepTimerSheetContent(
    currentOption: SleepTimerOption,
    currentCustomMinutes: Int,
    sleepTimerRemainingFlow: StateFlow<Long?>,
    headerFocusRequester: FocusRequester?,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onSelect: (SleepTimerOption) -> Unit,
    onSelectCustom: (Int) -> Unit,
) {
    val isTv = LocalIsTv.current
    val remainingMs by sleepTimerRemainingFlow.collectAsStateWithLifecycle()
    var customMinutes by remember(currentCustomMinutes) {
        mutableIntStateOf(((currentCustomMinutes.coerceIn(5, 240) + 2) / 5) * 5)
    }

    SheetHeader(
        title = stringResource(R.string.sheet_sleep_timer),
        onBack = onBack,
        onClose = onClose,
        focusRequester = headerFocusRequester,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = 2.dp),
    ) {
        SleepTimerOption.entries
            .filter { it != SleepTimerOption.CUSTOM }
            .forEach { option ->
                val selected = currentOption == option
                val label = when (option) {
                    SleepTimerOption.OFF -> stringResource(R.string.sheet_sleep_off)
                    SleepTimerOption.END_OF_VIDEO -> stringResource(R.string.sheet_sleep_end_of_video)
                    else -> stringResource(R.string.sheet_sleep_minutes, option.minutes ?: 0)
                }
                val badge = if (selected && remainingMs != null && remainingMs!! > 0L) {
                    TimeFormatter.formatDuration(remainingMs!!)
                } else {
                    null
                }
                SelectableOptionRow(
                    label = label,
                    badge = badge,
                    selected = selected,
                    onClick = { onSelect(option) },
                )
            }

        HorizontalDivider(
            color = ZakievColors.Divider.copy(alpha = 0.75f),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )

        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.sheet_sleep_custom_title),
                    color = ZakievColors.TextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (currentOption == SleepTimerOption.CUSTOM && remainingMs != null && remainingMs!! > 0L) {
                        Text(
                            text = TimeFormatter.formatDuration(remainingMs!!),
                            color = ActiveValueAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(ZakievColors.SurfaceElevated)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = formatSleepHoursMinutes(customMinutes),
                        color = ActiveValueAccent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DelayChip(
                    label = "-5",
                    modifier = Modifier.width(42.dp),
                    onClick = { customMinutes = (customMinutes - 5).coerceAtLeast(5) },
                )
                if (!isTv) {
                    Slider(
                        value = customMinutes.toFloat(),
                        onValueChange = { raw ->
                            customMinutes = ((raw / 5f).roundToInt() * 5).coerceIn(5, 240)
                        },
                        valueRange = 5f..240f,
                        steps = 46,
                        colors = SliderDefaults.colors(
                            thumbColor = ZakievColors.Accent,
                            activeTrackColor = ZakievColors.Accent,
                            inactiveTrackColor = ZakievColors.SurfaceElevated,
                            activeTickColor = Color.Transparent,
                            inactiveTickColor = Color.Transparent,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                DelayChip(
                    label = "+5",
                    modifier = Modifier.width(42.dp),
                    onClick = { customMinutes = (customMinutes + 5).coerceAtMost(240) },
                )
            }

            Spacer(Modifier.height(6.dp))
            val applyInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = { onSelectCustom(customMinutes) },
                interactionSource = applyInteraction,
                colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusHighlight(
                        shape = RoundedCornerShape(20.dp),
                        focusedScale = 1.03f,
                        interactionSource = applyInteraction,
                    ),
            ) {
                Text(
                    text = stringResource(R.string.sheet_sleep_custom_apply, formatSleepHoursMinutes(customMinutes)),
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun SheetHeader(
    title: String,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (onBack != null) 4.dp else 14.dp,
                    end = 6.dp,
                    top = 6.dp,
                    bottom = 4.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                TvIconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(34.dp)
                        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.action_back),
                        tint = ZakievColors.TextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(2.dp))
            }
            Text(
                text = title,
                color = ZakievColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TvIconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(34.dp)
                    .then(
                        if (onBack == null && focusRequester != null) {
                            Modifier.focusRequester(focusRequester)
                        } else {
                            Modifier
                        }
                    ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = ZakievColors.TextSecondary,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        HorizontalDivider(color = ZakievColors.Divider.copy(alpha = 0.65f))
    }
}

@Composable
private fun SelectableOptionRow(
    label: String,
    badge: String?,
    selected: Boolean,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvClickable(
                shape = RoundedCornerShape(10.dp),
                focusedScale = 1.0f,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = if (selected) ActiveValueAccent else ZakievColors.TextPrimary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = ZakievColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (badge != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = badge,
                color = if (selected) ActiveValueAccent else ZakievColors.TextSecondary,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(ZakievColors.SurfaceElevated)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = ActiveValueAccent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

fun formatSleepHoursMinutes(minutes: Int): String {
    val safe = minutes.coerceAtLeast(1)
    val h = safe / 60
    val m = safe % 60
    return if (h > 0) String.format(Locale.US, "%dh %02d", h, m) else "$m min"
}

@Composable
fun formatSleepTimerCompactValue(
    option: SleepTimerOption,
    customMinutes: Int,
    remainingMs: Long?,
): String = when (option) {
    SleepTimerOption.OFF -> stringResource(R.string.sheet_sleep_off)
    SleepTimerOption.END_OF_VIDEO -> stringResource(R.string.sheet_sleep_end_short)
    SleepTimerOption.CUSTOM -> if (remainingMs != null && remainingMs > 0L) {
        TimeFormatter.formatDuration(remainingMs)
    } else {
        formatSleepHoursMinutes(customMinutes)
    }
    else -> if (remainingMs != null && remainingMs > 0L) {
        TimeFormatter.formatDuration(remainingMs)
    } else {
        stringResource(R.string.sheet_sleep_minutes, option.minutes ?: 0)
    }
}

@Composable
fun formatSpeedLabel(speed: Float): String {
    return formatSpeedLabel(speed, stringResource(R.string.speed_normal_1x))
}

fun formatSpeedLabel(speed: Float, normalLabel: String): String {
    if (abs(speed - 1.0f) < 0.01f) return normalLabel
    val text = String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
    return "${text}x"
}
