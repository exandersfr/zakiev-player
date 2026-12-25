package fr.zakiev.player.player

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.zakiev.player.R
import fr.zakiev.player.data.RemoteImageCache
import fr.zakiev.player.data.ResumePolicy
import fr.zakiev.player.data.VideoThumbnailCache
import fr.zakiev.player.data.WatchStatus
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.model.PlaybackRecord
import fr.zakiev.player.model.PlaylistItem
import fr.zakiev.player.ui.components.RemoteBitmapImage
import fr.zakiev.player.ui.components.SmartMediaImage
import fr.zakiev.player.ui.theme.ZakievColors
import fr.zakiev.player.ui.tv.LocalIsTv
import fr.zakiev.player.ui.tv.TvIconButton
import fr.zakiev.player.ui.tv.tvClickable
import fr.zakiev.player.util.TimeFormatter
import kotlinx.coroutines.launch

private val InfoBannerScrimBrush = Brush.verticalGradient(listOf(Color.Transparent, Color(0xB30E0E13)))

enum class PlayerSidePanelType {
    NONE,
    EPISODES,
    INFO,
}

/**
 * Right-side sliding drawer overlay for "Plus d'épisodes" and "Infos TMDB"
 * that lets playback continue uninterrupted on the left while browsing.
 */
@Composable
fun PlayerSidePanelOverlay(
    panelType: PlayerSidePanelType,
    folderName: String,
    playlist: List<PlaylistItem>,
    currentIndex: Int,
    currentMediaKey: String,
    currentRawTitle: String,
    metadataMap: Map<String, MediaMetadata>,
    historyMap: Map<String, PlaybackRecord>,
    remoteImageCache: RemoteImageCache,
    thumbnailCache: VideoThumbnailCache,
    onSelectEpisode: (Int) -> Unit,
    onSwitchPanel: (PlayerSidePanelType) -> Unit,
    onRefreshTmdb: () -> Unit,
    onClose: () -> Unit,
) {
    val isVisible = panelType != PlayerSidePanelType.NONE
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // Preserve last rendered panel content during slide-out exit animation
    var renderedPanel by remember {
        mutableStateOf(
            panelType.takeIf { it != PlayerSidePanelType.NONE } ?: PlayerSidePanelType.EPISODES
        )
    }
    LaunchedEffect(panelType) {
        if (panelType != PlayerSidePanelType.NONE) {
            renderedPanel = panelType
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Click-outside scrim (left area stays visible so the video keeps playing cleanly; non-focusable on TV)
        AnimatedVisibility(
            visible = isVisible,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x4D000000))
                    .pointerInput(Unit) {
                        detectTapGestures { onClose() }
                    }
            )
        }

        // Right-side sliding drawer
        AnimatedVisibility(
            visible = isVisible,
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            val panelWidthFraction = if (isLandscape) 0.44f else 0.88f
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(panelWidthFraction)
                    .background(Color(0xEB0E0E13))
                    .pointerInput(Unit) {
                        detectTapGestures { /* Consume touch taps inside panel without stealing D-Pad focus */ }
                    }
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End
                        )
                    ),
            ) {
                when (renderedPanel) {
                    PlayerSidePanelType.EPISODES -> EpisodesPanelContent(
                        folderName = folderName,
                        playlist = playlist,
                        currentIndex = currentIndex,
                        metadataMap = metadataMap,
                        historyMap = historyMap,
                        remoteImageCache = remoteImageCache,
                        thumbnailCache = thumbnailCache,
                        onSelectEpisode = onSelectEpisode,
                        onOpenInfo = { onSwitchPanel(PlayerSidePanelType.INFO) },
                        onClose = onClose,
                    )

                    PlayerSidePanelType.INFO -> MediaInfoPanelContent(
                        metadata = metadataMap[currentMediaKey],
                        fallbackTitle = currentRawTitle,
                        remoteImageCache = remoteImageCache,
                        hasEpisodes = playlist.size > 1,
                        onOpenEpisodes = { onSwitchPanel(PlayerSidePanelType.EPISODES) },
                        onRefreshTmdb = onRefreshTmdb,
                        onClose = onClose,
                    )

                    PlayerSidePanelType.NONE -> Unit
                }
            }
        }
    }
}

@Composable
private fun EpisodesPanelContent(
    folderName: String,
    playlist: List<PlaylistItem>,
    currentIndex: Int,
    metadataMap: Map<String, MediaMetadata>,
    historyMap: Map<String, PlaybackRecord>,
    remoteImageCache: RemoteImageCache,
    thumbnailCache: VideoThumbnailCache,
    onSelectEpisode: (Int) -> Unit,
    onOpenInfo: () -> Unit,
    onClose: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val closeFocusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()

    // Auto-scroll straight to current episode so upcoming episodes appear right below
    LaunchedEffect(currentIndex, playlist.size) {
        if (currentIndex >= 0 && currentIndex < playlist.size) {
            listState.scrollToItem(index = currentIndex, scrollOffset = -20)
        }
    }
    if (isTv) {
        LaunchedEffect(Unit) {
            runCatching { closeFocusRequester.requestFocus() }
        }
    }

    // Header
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.player_more_episodes),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = buildString {
                if (folderName.isNotBlank()) append(folderName)
                if (playlist.isNotEmpty()) {
                    if (isNotEmpty()) append(" • ")
                    append("${(currentIndex + 1).coerceAtLeast(1)}/${playlist.size}")
                }
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = ZakievColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TvIconButton(onClick = onOpenInfo) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = stringResource(R.string.panel_tmdb_info),
                tint = ZakievColors.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        TvIconButton(
            onClick = onClose,
            modifier = Modifier.focusRequester(closeFocusRequester),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.action_close),
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
    }

    HorizontalDivider(color = Color(0x22FFFFFF))

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(playlist, key = { idx, item -> "${item.mediaKey}#$idx" }) { index, item ->
            val isCurrent = index == currentIndex
            val meta = metadataMap[item.mediaKey]
            val record = historyMap[item.mediaKey]

            EpisodeDrawerRow(
                index = index,
                item = item,
                metadata = meta,
                record = record,
                isCurrent = isCurrent,
                remoteImageCache = remoteImageCache,
                thumbnailCache = thumbnailCache,
                onClick = { onSelectEpisode(index) },
            )
        }
    }
}

@Composable
private fun EpisodeDrawerRow(
    index: Int,
    item: PlaylistItem,
    metadata: MediaMetadata?,
    record: PlaybackRecord?,
    isCurrent: Boolean,
    remoteImageCache: RemoteImageCache,
    thumbnailCache: VideoThumbnailCache,
    onClick: () -> Unit,
) {
    val bgColor = if (isCurrent) Color(0x29FF0033) else Color(0x14FFFFFF)
    val borderColor = if (isCurrent) Color(0xCCFF0033) else Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvClickable(
                shape = RoundedCornerShape(12.dp),
                focusedScale = 1.02f,
                onClick = onClick,
            )
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 16:9 Thumbnail
        Box(
            modifier = Modifier
                .width(106.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black),
        ) {
            SmartMediaImage(
                remoteUrl = metadata?.preferredLandscapeImageUrl,
                localCacheKey = item.mediaKey,
                localUri = item.uri,
                localFilePath = item.filePath,
                durationMs = item.durationMs,
                remoteImageCache = remoteImageCache,
                thumbnailCache = thumbnailCache,
                modifier = Modifier.fillMaxSize(),
            )

            if (!item.isAvailable) {
                Text(
                    text = stringResource(R.string.badge_offline),
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xE6D97706))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            } else if (isCurrent) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xE0FF0033))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(11.dp),
                    )
                    Text(
                        text = stringResource(R.string.badge_now_playing),
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            val dur = item.durationMs.takeIf { it > 0L }
                ?: (metadata?.runtimeMinutes?.let { it * 60_000L } ?: 0L)
            if (dur > 0L) {
                Text(
                    text = TimeFormatter.formatDuration(dur),
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xCC000000))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }

            val remoteUpdatedMs = item.remoteProgressUpdatedAtSec * 1000L
            val (effectivePos, effectiveDur) = when {
                item.remoteProgressDurationMs > 0L && (record == null || remoteUpdatedMs > record.lastPlayedAt) ->
                    item.remoteProgressPositionMs to item.remoteProgressDurationMs
                record != null && record.durationMs > 0L ->
                    record.positionMs to record.durationMs
                else -> 0L to 0L
            }
            if (effectiveDur > 0L) {
                when (ResumePolicy.watchStatus(effectivePos, effectiveDur)) {
                    WatchStatus.UNWATCHED -> Unit
                    WatchStatus.COMPLETED -> {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(Color(0xFF22C55E)),
                        )
                    }
                    WatchStatus.IN_PROGRESS -> {
                        val frac = ResumePolicy.progressFraction(effectivePos, effectiveDur)
                            .coerceIn(0.04f, 1f)
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(Color(0x44FFFFFF)),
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
        }

        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            val titleText = metadata?.drawerEpisodeTitle ?: item.title
            Text(
                text = titleText,
                color = if (isCurrent) Color.White else Color(0xFFECECF2),
                fontSize = 13.sp,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 16.sp,
            )

            val metaLine = buildList {
                metadata?.episodeCode?.let { add(it) } ?: add("#${index + 1}")
                metadata?.formattedRating?.let { add("★ $it") }
            }.joinToString(" • ")

            Text(
                text = metaLine,
                color = if (isCurrent) Color(0xFFFF7A85) else ZakievColors.TextSecondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 2.dp),
            )

            if (!metadata?.overview.isNullOrBlank()) {
                Text(
                    text = metadata!!.overview,
                    color = ZakievColors.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 14.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaInfoPanelContent(
    metadata: MediaMetadata?,
    fallbackTitle: String,
    remoteImageCache: RemoteImageCache,
    hasEpisodes: Boolean,
    onOpenEpisodes: () -> Unit,
    onRefreshTmdb: () -> Unit,
    onClose: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val closeFocusRequester = remember { FocusRequester() }
    if (isTv) {
        LaunchedEffect(Unit) {
            runCatching { closeFocusRequester.requestFocus() }
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.panel_tmdb_info),
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (hasEpisodes) {
            Text(
                text = stringResource(R.string.panel_episodes),
                color = Color(0xFFFF4B5C),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .tvClickable(shape = RoundedCornerShape(12.dp), focusedScale = 1.05f, onClick = onOpenEpisodes)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        TvIconButton(onClick = onRefreshTmdb) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.cd_refresh_tmdb),
                tint = ZakievColors.TextSecondary,
                modifier = Modifier.size(19.dp),
            )
        }
        TvIconButton(
            onClick = onClose,
            modifier = Modifier.focusRequester(closeFocusRequester),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.action_close),
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
    }

    HorizontalDivider(color = Color(0x22FFFFFF))

    val infoScrollState = rememberScrollState()
    val infoScope = rememberCoroutineScope()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isTv) {
                    Modifier
                        .focusable()
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown) {
                                when (keyEvent.key) {
                                    Key.DirectionDown -> {
                                        infoScope.launch {
                                            infoScrollState.animateScrollTo(
                                                (infoScrollState.value + 160).coerceAtMost(infoScrollState.maxValue)
                                            )
                                        }
                                        true
                                    }
                                    Key.DirectionUp -> {
                                        if (infoScrollState.value > 0) {
                                            infoScope.launch {
                                                infoScrollState.animateScrollTo(
                                                    (infoScrollState.value - 160).coerceAtLeast(0)
                                                )
                                            }
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    else -> false
                                }
                            } else {
                                false
                            }
                        }
                } else {
                    Modifier
                }
            )
            .verticalScroll(infoScrollState)
            .padding(14.dp),
    ) {
        if (metadata == null) {
            Spacer(Modifier.height(24.dp))
            Text(
                text = fallbackTitle,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.panel_tmdb_not_found),
                color = ZakievColors.TextSecondary,
                fontSize = 13.sp,
            )
            return@Column
        }

        // Backdrop / Episode Still banner
        val bannerUrl = metadata.preferredLandscapeImageUrl
        if (bannerUrl != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black),
            ) {
                RemoteBitmapImage(
                    url = bannerUrl,
                    remoteImageCache = remoteImageCache,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(InfoBannerScrimBrush)
                )
                metadata.formattedRating?.let { rating ->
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
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = Color(0xFFFFC107),
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "$rating / 10",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        Text(
            text = metadata.title,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
        )

        if (metadata.isEpisode) {
            val epHeader = listOfNotNull(metadata.episodeCode, metadata.episodeTitle).joinToString(" — ")
            if (epHeader.isNotBlank()) {
                Text(
                    text = epHeader,
                    color = Color(0xFFFF5A6A),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }

        val quickFacts = buildList {
            metadata.year?.let { add(it) }
            metadata.runtimeMinutes?.let { mins ->
                val h = mins / 60
                val m = mins % 60
                add(if (h > 0) "${h}h ${m}min" else "${m} min")
            }
            if (bannerUrl == null) {
                metadata.formattedRating?.let { add("★ $it/10") }
            }
        }
        if (quickFacts.isNotEmpty()) {
            Text(
                text = quickFacts.joinToString(" • "),
                color = ZakievColors.TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (metadata.genres.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                metadata.genres.forEach { genre ->
                    Surface(
                        color = Color(0x1FFFFFFF),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = genre,
                            color = Color(0xFFDFDFE8),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        if (metadata.overview.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.label_synopsis),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = metadata.overview,
                color = Color(0xFFD0D0DC),
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
            )
        }

        if (!metadata.director.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.label_director, metadata.director),
                color = ZakievColors.TextSecondary,
                fontSize = 12.sp,
            )
        }

        if (metadata.cast.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.label_cast, metadata.cast.joinToString(", ")),
                color = ZakievColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
    }
}
