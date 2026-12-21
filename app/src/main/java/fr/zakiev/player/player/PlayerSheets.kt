package fr.zakiev.player.player

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Replay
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.zakiev.player.R
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.model.PlayerUiState
import fr.zakiev.player.model.TrackOption
import fr.zakiev.player.model.VideoScaleMode
import fr.zakiev.player.ui.theme.ZakievColors
import fr.zakiev.player.ui.tv.LocalIsTv
import fr.zakiev.player.ui.tv.tvClickable
import fr.zakiev.player.ui.tv.tvFocusHighlight
import java.util.Locale
import kotlin.math.roundToInt

enum class PlayerSheetType {
    SETTINGS,
    AUDIO,
    SUBTITLES,
    SPEED,
    SCALE,
}

private val SPEED_OPTIONS = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerBottomSheetHost(
    activeSheet: PlayerSheetType?,
    state: PlayerUiState,
    currentMetadata: MediaMetadata?,
    onDismiss: () -> Unit,
    onOpenSheet: (PlayerSheetType) -> Unit,
    onOpenMediaInfoPanel: () -> Unit,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int) -> Unit,
    onPickExternalSubtitle: () -> Unit,
    onAdjustSubtitleDelay: (Long) -> Unit,
    onResetSubtitleDelay: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectScaleMode: (VideoScaleMode) -> Unit,
    onToggleManualZoom: (Boolean) -> Unit,
    onResetManualZoom: () -> Unit,
    onToggleAutoPip: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
    onEnterBackgroundAudio: () -> Unit,
) {
    if (activeSheet == null) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ZakievColors.Surface,
        contentColor = ZakievColors.TextPrimary,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 14.dp, bottom = 16.dp),
        ) {
            when (activeSheet) {
                PlayerSheetType.SETTINGS -> SettingsMenuContent(
                    state = state,
                    currentMetadata = currentMetadata,
                    onOpenSheet = onOpenSheet,
                    onOpenInfo = {
                        onDismiss()
                        onOpenMediaInfoPanel()
                    },
                    onToggleManualZoom = onToggleManualZoom,
                    onToggleAutoPip = onToggleAutoPip,
                    onEnterPip = {
                        onDismiss()
                        onEnterPip()
                    },
                    onEnterBackgroundAudio = {
                        onDismiss()
                        onEnterBackgroundAudio()
                    },
                )

                PlayerSheetType.AUDIO -> TrackListContent(
                    title = stringResource(R.string.sheet_audio_tracks),
                    emptyMessage = stringResource(R.string.sheet_no_extra_audio),
                    tracks = state.audioTracks,
                    onSelect = {
                        onSelectAudio(it)
                        onDismiss()
                    },
                )

                PlayerSheetType.SUBTITLES -> SubtitlesSheetContent(
                    tracks = state.subtitleTracks,
                    subtitleDelayMs = state.subtitleDelayMs,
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
                    onSelect = {
                        onSelectSpeed(it)
                        onDismiss()
                    },
                )

                PlayerSheetType.SCALE -> ScaleModeSheetContent(
                    currentMode = state.scaleMode,
                    manualZoomEnabled = state.manualZoomEnabled,
                    manualZoomFactor = state.manualZoomFactor,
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
            }
        }
    }
}

@Composable
private fun SettingsMenuContent(
    state: PlayerUiState,
    currentMetadata: MediaMetadata?,
    onOpenSheet: (PlayerSheetType) -> Unit,
    onOpenInfo: () -> Unit,
    onToggleManualZoom: (Boolean) -> Unit,
    onToggleAutoPip: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
    onEnterBackgroundAudio: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val activeAudioName = state.audioTracks.firstOrNull { it.isSelected }?.name ?: stringResource(R.string.sheet_default)
    val activeSubName = state.subtitleTracks.firstOrNull { it.isSelected }?.name ?: stringResource(R.string.track_disabled)
    val infoValue = currentMetadata?.let { meta ->
        listOfNotNull(meta.formattedRating?.let { "★ $it" }, meta.year).joinToString(" • ").ifBlank { stringResource(R.string.sheet_view_details) }
    } ?: stringResource(R.string.action_search)
    val formatValue = if (state.manualZoomFactor > 1.01f) {
        stringResource(R.string.sheet_manual_zoom_percent, (state.manualZoomFactor * 100f).roundToInt())
    } else {
        stringResource(state.scaleMode.labelRes)
    }

    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        SheetHeader(title = stringResource(R.string.settings_title))
        SettingsMenuRow(
            icon = Icons.Rounded.Info,
            label = stringResource(R.string.sheet_tmdb_info),
            value = infoValue,
            onClick = onOpenInfo,
        )
        SettingsMenuRow(
            icon = Icons.Rounded.Audiotrack,
            label = stringResource(R.string.sheet_audio_track),
            value = activeAudioName,
            onClick = { onOpenSheet(PlayerSheetType.AUDIO) },
        )
        SettingsMenuRow(
            icon = Icons.Rounded.ClosedCaption,
            label = stringResource(R.string.player_subtitles),
            value = activeSubName,
            onClick = { onOpenSheet(PlayerSheetType.SUBTITLES) },
        )
        SettingsMenuRow(
            icon = Icons.Rounded.Speed,
            label = stringResource(R.string.sheet_playback_speed),
            value = formatSpeedLabel(state.playbackSpeed),
            onClick = { onOpenSheet(PlayerSheetType.SPEED) },
        )
        SettingsMenuRow(
            icon = Icons.Rounded.AspectRatio,
            label = stringResource(R.string.player_scale_mode),
            value = formatValue,
            onClick = { onOpenSheet(PlayerSheetType.SCALE) },
        )
        if (!isTv) {
            ManualZoomToggleRow(
                enabled = state.manualZoomEnabled,
                onToggle = onToggleManualZoom,
            )
            HorizontalDivider(color = ZakievColors.Divider, modifier = Modifier.padding(vertical = 4.dp))
            SettingsMenuRow(
                icon = Icons.Rounded.PictureInPictureAlt,
                label = stringResource(R.string.sheet_pip_mode),
                value = stringResource(R.string.sheet_floating_window),
                onClick = onEnterPip,
            )
            SettingsMenuRow(
                icon = Icons.Rounded.Headphones,
                label = stringResource(R.string.sheet_bg_audio),
                value = stringResource(R.string.sheet_bg_audio_sub),
                onClick = onEnterBackgroundAudio,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvClickable(
                        shape = RoundedCornerShape(10.dp),
                        focusedScale = 1.0f,
                        onClick = { onToggleAutoPip(!state.autoPipEnabled) },
                    )
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PictureInPictureAlt,
                    contentDescription = null,
                    tint = ZakievColors.TextSecondary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.sheet_auto_pip_title),
                        color = ZakievColors.TextPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = stringResource(if (state.autoPipEnabled) R.string.sheet_auto_pip_on else R.string.sheet_auto_pip_off),
                        color = ZakievColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = state.autoPipEnabled,
                    onCheckedChange = onToggleAutoPip,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = ZakievColors.Accent,
                    ),
                )
            }
        }
    }
}

@Composable
private fun SettingsMenuRow(
    icon: ImageVector,
    label: String,
    value: String,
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
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = ZakievColors.TextSecondary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            color = ZakievColors.TextPrimary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            color = ZakievColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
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
    onSelect: (Int) -> Unit,
) {
    SheetHeader(title = title)
    if (tracks.isEmpty()) {
        Text(
            text = emptyMessage,
            color = ZakievColors.TextSecondary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
        )
    } else {
        val externalBadge = stringResource(R.string.badge_external)
        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            items(tracks, key = { it.id }) { track ->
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
    onSelect: (Int) -> Unit,
    onPickExternal: () -> Unit,
    onAdjustDelay: (Long) -> Unit,
    onResetDelay: () -> Unit,
) {
    SheetHeader(title = stringResource(R.string.player_subtitles))
    val externalBadge = stringResource(R.string.badge_external)

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .height((tracks.size.coerceIn(1, 5) * 48).dp),
    ) {
        items(tracks, key = { it.id }) { track ->
            SelectableOptionRow(
                label = track.name,
                badge = if (track.isExternal) externalBadge else null,
                selected = track.isSelected,
                onClick = { onSelect(track.id) },
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    Button(
        onClick = onPickExternal,
        colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.SurfaceElevated),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.FolderOpen,
            contentDescription = null,
            tint = ZakievColors.Accent,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.sheet_load_sub_file), color = ZakievColors.TextPrimary)
    }

    Spacer(Modifier.height(12.dp))
    HorizontalDivider(color = ZakievColors.Divider)
    Spacer(Modifier.height(10.dp))

    Column(modifier = Modifier.padding(horizontal = 20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.sheet_sub_sync),
                color = ZakievColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            val delayText = when {
                subtitleDelayMs == 0L -> "0 ms"
                subtitleDelayMs > 0L -> "+$subtitleDelayMs ms"
                else -> "$subtitleDelayMs ms"
            }
            Text(
                text = delayText,
                color = if (subtitleDelayMs == 0L) ZakievColors.TextPrimary else ZakievColors.Accent,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DelayChip("-500ms", Modifier.weight(1f)) { onAdjustDelay(-500L) }
            DelayChip("-100ms", Modifier.weight(1f)) { onAdjustDelay(-100L) }
            DelayChip("0", Modifier.weight(0.8f), onClick = onResetDelay)
            DelayChip("+100ms", Modifier.weight(1f)) { onAdjustDelay(100L) }
            DelayChip("+500ms", Modifier.weight(1f)) { onAdjustDelay(500L) }
        }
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
            .height(34.dp)
            .tvFocusHighlight(
                shape = RoundedCornerShape(10.dp),
                borderWidth = 2.dp,
                focusedScale = 1.05f,
                interactionSource = interactionSource,
            ),
        contentPadding = PaddingValues(horizontal = 4.dp),
        shape = RoundedCornerShape(10.dp),
    ) {
        Text(label, color = ZakievColors.TextPrimary, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun SpeedSheetContent(
    currentSpeed: Float,
    onSelect: (Float) -> Unit,
) {
    SheetHeader(title = stringResource(R.string.sheet_playback_speed))
    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        SPEED_OPTIONS.forEach { speed ->
            val isSelected = kotlin.math.abs(currentSpeed - speed) < 0.01f
            SelectableOptionRow(
                label = formatSpeedLabel(speed),
                badge = null,
                selected = isSelected,
                onClick = { onSelect(speed) },
            )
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
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.ZoomIn,
            contentDescription = null,
            tint = if (enabled) ZakievColors.Accent else ZakievColors.TextSecondary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.sheet_manual_zoom_pinch),
                color = ZakievColors.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(if (enabled) R.string.sheet_manual_zoom_on else R.string.sheet_manual_zoom_off),
                color = ZakievColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = onToggle,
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
    onToggleManualZoom: (Boolean) -> Unit,
    onResetManualZoom: () -> Unit,
    onSelect: (VideoScaleMode) -> Unit,
) {
    val isTv = LocalIsTv.current
    val isManualZoomActive = manualZoomFactor > 1.01f
    SheetHeader(title = stringResource(R.string.player_scale_mode))
    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay,
                        contentDescription = null,
                        tint = ZakievColors.Accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.sheet_reset_zoom, (manualZoomFactor * 100f).roundToInt()),
                        color = ZakievColors.TextPrimary,
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
            HorizontalDivider(color = ZakievColors.Divider, modifier = Modifier.padding(vertical = 4.dp))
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
private fun SheetHeader(title: String) {
    Text(
        text = title,
        color = ZakievColors.TextPrimary,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    )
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
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = if (selected) ZakievColors.Accent else ZakievColors.TextPrimary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = ZakievColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (badge != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = badge,
                color = ZakievColors.TextSecondary,
                fontSize = 11.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(ZakievColors.SurfaceElevated)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (selected) {
            Spacer(Modifier.width(10.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = ZakievColors.Accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun formatSpeedLabel(speed: Float): String {
    return formatSpeedLabel(speed, stringResource(R.string.speed_normal_1x))
}

fun formatSpeedLabel(speed: Float, normalLabel: String): String {
    if (kotlin.math.abs(speed - 1.0f) < 0.01f) return normalLabel
    val text = String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
    return "${text}x"
}
