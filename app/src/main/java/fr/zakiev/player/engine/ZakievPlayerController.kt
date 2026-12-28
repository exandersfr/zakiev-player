package fr.zakiev.player.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import fr.zakiev.player.BuildConfig
import fr.zakiev.player.data.DiscoveredSubtitle
import fr.zakiev.player.util.NetBounds
import fr.zakiev.player.util.VideoZoomMath
import fr.zakiev.player.R
import fr.zakiev.player.data.FolderPlaylistResolver
import fr.zakiev.player.data.PlaybackHistoryStore
import fr.zakiev.player.data.PlayerPreferencesStore
import fr.zakiev.player.data.RemoteServerClient
import fr.zakiev.player.data.ResumePolicy
import fr.zakiev.player.data.SubtitleFinder
import fr.zakiev.player.data.TmdbMetadataRepository
import fr.zakiev.player.model.PlaybackRecord
import fr.zakiev.player.model.PlayerUiState
import fr.zakiev.player.model.PlaylistItem
import fr.zakiev.player.model.RemoteMediaItem
import fr.zakiev.player.model.RemoteSubtitleItem
import fr.zakiev.player.model.SleepTimerOption
import fr.zakiev.player.model.TrackOption
import fr.zakiev.player.model.VideoScaleMode
import fr.zakiev.player.service.PlaybackService
import fr.zakiev.player.ui.tv.TvBranding
import fr.zakiev.player.ui.tv.TvDeviceDetector
import fr.zakiev.player.util.AppLanguageManager
import fr.zakiev.player.util.AudioTrackCandidate
import fr.zakiev.player.util.AudioTrackSelector
import fr.zakiev.player.util.ChapterMarkerDetector
import fr.zakiev.player.util.DetectedPlaybackMarkers
import fr.zakiev.player.util.MediaChapter
import fr.zakiev.player.util.UriMetaResolver
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.util.concurrent.Executors

data class PlaybackProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
)

class ZakievPlayerController(
    private val appContext: Context,
    private val historyStore: PlaybackHistoryStore,
    private val playlistResolver: FolderPlaylistResolver,
    private val tmdbRepository: TmdbMetadataRepository,
    private val remoteServerClient: RemoteServerClient,
    private val playerPreferencesStore: PlayerPreferencesStore,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val isTvDevice: Boolean by lazy { TvDeviceDetector.isTv(appContext) }
    private val ioScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }
    )
    // Serialized single-lane IO dispatcher so rapid progress saves never overwrite each other out of order
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val persistScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + CoroutineExceptionHandler { _, _ -> }
    )
    // Serialized remote progress sync mutex (`VLC-06`)
    private val remoteProgressMutex = Mutex()
    // Single-threaded native LibVLC teardown executor so stop()/release() never freezes the Main thread (`VLC-05`)
    private val vlcTeardownExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Zakiev-VlcTeardown").apply { isDaemon = true }
    }

    private val _state = MutableStateFlow(
        PlayerUiState(
            autoPipEnabled = playerPreferencesStore.preferences.value.autoPipEnabled,
            manualZoomEnabled = playerPreferencesStore.preferences.value.manualZoomEnabled,
            autoPlayNextEpisode = playerPreferencesStore.preferences.value.autoPlayNextEpisode,
        )
    )
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    // Dedicated high-frequency flow for TimeChanged (~3-4 Hz) so full PlayerScreen / LibraryScreen never recompose on ticks
    private val _progress = MutableStateFlow(PlaybackProgress())
    val progress: StateFlow<PlaybackProgress> = _progress.asStateFlow()

    // Dedicated high-frequency flow for continuous manual pinch zoom (~60 Hz) so full PlayerScreen never recomposes while pinching
    private val _zoomFactor = MutableStateFlow(VideoZoomMath.MIN_MANUAL_ZOOM)
    val zoomFactor: StateFlow<Float> = _zoomFactor.asStateFlow()

    // Dedicated 1 Hz flow for sleep timer countdown so PlaybackService & PlayerScreen never recompose/wake every second
    private val _sleepTimerRemainingMs = MutableStateFlow<Long?>(null)
    val sleepTimerRemainingMs: StateFlow<Long?> = _sleepTimerRemainingMs.asStateFlow()

    private var libVlc: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null
    private var attachedLayout: VLCVideoLayout? = null
    private var isLayoutAttachedToPlayer: Boolean = false
    private var isInPipMode: Boolean = false
    private var activePfd: ParcelFileDescriptor? = null

    private var mediaGeneration: Long = 0L
    private var openJob: Job? = null
    private var pendingRemoteMediaKey: String? = null
    private var pendingOpen: (() -> Unit)? = null
    private var hasEnteredPlayingForCurrentMedia: Boolean = false
    private var awaitingInitialSeekCompletion: Boolean = false

    val isAwaitingTransientFocusResume: Boolean
        get() = resumeAfterTransientFocusLoss

    val isOpeningNextMedia: Boolean
        get() = openJob?.isActive == true
    private var remoteSubsJob: Job? = null
    private var playlistJob: Job? = null

    private var currentUri: Uri? = null
    private var currentFilePath: String? = null
    private var currentMediaKey: String = ""
    private var currentTitle: String = ""
    private var currentRemoteItemId: String? = null
    private var currentRemoteSubtitles: List<RemoteSubtitleItem> = emptyList()
    private var currentIsFromExternal: Boolean = false
    private var currentHintWidth: Int = 0
    private var currentHintHeight: Int = 0

    private var normalSpeed: Float = 1.0f
    private var pendingResumePositionMs: Long = 0L
    private var pendingSavedAudioTrackId: Int? = null
    private var pendingSavedSubtitleTrackId: Int? = null
    private var pendingSavedSubtitleDelayMs: Long = 0L
    private var hasAppliedInitialRestore: Boolean = false
    private var hasRestoredTracksForCurrentMedia: Boolean = false
    private var hasAppliedPreferredAudio: Boolean = false
    private var hasAutoSelectedSiblingSub: Boolean = false
    private var needsVideoSurfaceRefreshOnReattach: Boolean = false
    private var pendingPostReattachFrameRefresh: Boolean = false
    private var sawVoutLossDuringPlayback: Boolean = false
    private var lastKnownVideoTrackId: Int? = null
    private var discoveredSiblingSubtitles: List<DiscoveredSubtitle> = emptyList()
    private val externalSubtitleNames = mutableSetOf<String>()
    private val loadedRemoteSubtitleDisplayNames = mutableListOf<String>()

    private var lastSeekElapsedMs: Long = 0L
    private var lastPersistElapsedMs: Long = 0L
    private var lastChaptersLoadedForDurationMs: Long = -1L
    private var sleepTimerDeadlineElapsedMs: Long? = null

    private val sleepTimerTickRunnable = object : Runnable {
        override fun run() {
            val deadline = sleepTimerDeadlineElapsedMs ?: return
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0L) {
                sleepTimerDeadlineElapsedMs = null
                _sleepTimerRemainingMs.value = null
                _state.update {
                    it.copy(
                        sleepTimerOption = SleepTimerOption.OFF,
                        sleepTimerCustomMinutes = null,
                        sleepTimerRemainingMs = null,
                    )
                }
                if (_state.value.isPlaying) {
                    pause()
                }
            } else {
                _sleepTimerRemainingMs.value = remaining
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }
    private var resumeAfterTransientFocusLoss: Boolean = false
    private var noisyReceiverRegistered: Boolean = false

    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        mainHandler.post {
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    resumeAfterTransientFocusLoss = false
                    pause()
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    if (_state.value.isPlaying) {
                        resumeAfterTransientFocusLoss = true
                        pause(abandonFocus = false)
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    mediaPlayer?.volume = 35
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    mediaPlayer?.volume = 100
                    if (resumeAfterTransientFocusLoss) {
                        resumeAfterTransientFocusLoss = false
                        play()
                    }
                }
            }
        }
    }

    private val audioFocusRequest: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build()
        )
        .setAcceptsDelayedFocusGain(true)
        .setOnAudioFocusChangeListener(audioFocusListener, mainHandler)
        .build()

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pause()
            }
        }
    }

    private val bannerClearRunnable = Runnable {
        _state.update { it.copy(statusBanner = null) }
    }

    private val resumeBannerClearRunnable = Runnable {
        _state.update { it.copy(resumedFromMs = null) }
    }

    private val refreshTracksRunnable = Runnable {
        refreshTracks()
    }

    private val restoreTracksRunnable = Runnable {
        restoreSavedTracksIfPresent()
    }

    private val coalescedTrackUpdateRunnable = Runnable {
        updateVideoDimensions()
        refreshTracks()
    }

    private val reapplyZoomRunnable = Runnable {
        if (!isInPipMode) {
            val z = _zoomFactor.value
            if (z > 1.001f) {
                applyManualZoomInternal(z)
            }
        }
    }

    private val postReattachFrameRefreshRunnable = Runnable {
        if (!pendingPostReattachFrameRefresh) return@Runnable
        pendingPostReattachFrameRefresh = false
        if (!isLayoutAttachedToPlayer || attachedLayout == null || isInPipMode) return@Runnable
        val player = mediaPlayer ?: return@Runnable
        val snap = _state.value
        if (!snap.hasMedia || snap.isEnded) return@Runnable

        // If LibVLC disabled the video track when the surface detached, restore it cleanly
        if (player.videoTrack == -1) {
            val tracks = player.videoTracks?.toList().orEmpty()
            val targetVt = lastKnownVideoTrackId?.takeIf { id -> tracks.any { it.id == id } }
                ?: tracks.firstOrNull { it.id != -1 }?.id
            if (targetVt != null) {
                runCatching { player.videoTrack = targetVt }
            }
        }

        runCatching { player.updateVideoSurfaces() }

        // Trigger a single fast keyframe flush at the current playback position so MediaCodec
        // immediately renders the 4K/HEVC frame instead of staying black until the next IDR keyframe.
        val currentPos = player.time.takeIf { it > 0L } ?: _progress.value.positionMs
        if (currentPos > 0L) {
            lastSeekElapsedMs = SystemClock.elapsedRealtime()
            runCatching { player.setTime(currentPos, true) }
                .onFailure { runCatching { player.time = currentPos } }
        }

        if (_zoomFactor.value > 1.001f) {
            mainHandler.removeCallbacks(reapplyZoomRunnable)
            mainHandler.post(reapplyZoomRunnable)
        }
    }

    private fun schedulePostReattachFrameRefresh(delayMs: Long) {
        pendingPostReattachFrameRefresh = true
        mainHandler.removeCallbacks(postReattachFrameRefreshRunnable)
        mainHandler.postDelayed(postReattachFrameRefreshRunnable, delayMs)
    }

    private val layoutBoundsChangeListener = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
        if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) {
            if (!isInPipMode && _zoomFactor.value > 1.001f) {
                // Run right after LibVLC VideoHelper's own posted updateVideoSurfaces() runnable
                mainHandler.removeCallbacks(reapplyZoomRunnable)
                mainHandler.post(reapplyZoomRunnable)
            }
        }
    }

    init {
        ioScope.launch {
            playerPreferencesStore.preferences.collect { prefs ->
                runOnMain {
                    if (_state.value.manualZoomEnabled != prefs.manualZoomEnabled) {
                        _state.update { it.copy(manualZoomEnabled = prefs.manualZoomEnabled) }
                        if (!prefs.manualZoomEnabled && _zoomFactor.value > 1.001f) {
                            val targetMode = if (_zoomFactor.value >= 1.12f) VideoScaleMode.FILL else VideoScaleMode.FIT
                            setScaleMode(targetMode, showFeedback = false)
                        }
                    }
                    if (_state.value.autoPlayNextEpisode != prefs.autoPlayNextEpisode) {
                        _state.update { it.copy(autoPlayNextEpisode = prefs.autoPlayNextEpisode) }
                    }
                    if (_state.value.autoPipEnabled != prefs.autoPipEnabled) {
                        _state.update { it.copy(autoPipEnabled = prefs.autoPipEnabled) }
                    }
                }
            }
        }
    }

    private fun ensurePlayerInitialized(): MediaPlayer {
        mediaPlayer?.let { return it }

        // LibVLC options tuned for low-latency startup, hardware decoding, and low CPU/thermal footprint.
        val options = arrayListOf(
            "--file-caching=150",
            "--network-caching=800",
            "--avcodec-hw=any",
            "--avcodec-fast",
            "--audio-time-stretch",
            "--sub-text-scale=100",
            "--freetype-rel-fontsize=18",
            "--no-stats",
        )
        if (!BuildConfig.DEBUG) {
            options.add("--quiet")
        }

        val vlc = LibVLC(appContext, options)
        val player = MediaPlayer(vlc).apply {
            setEventListener { event -> handleVlcEvent(event) }
        }
        libVlc = vlc
        mediaPlayer = player
        isLayoutAttachedToPlayer = false
        attachedLayout?.let { layout ->
            player.attachViews(layout, null, true, false)
            player.videoScale = _state.value.scaleMode.toVlcScaleType()
            isLayoutAttachedToPlayer = true
            if (!isInPipMode && _zoomFactor.value > 1.001f) {
                mainHandler.removeCallbacks(reapplyZoomRunnable)
                mainHandler.post(reapplyZoomRunnable)
            }
        }
        return player
    }

    fun openRemoteMedia(
        item: RemoteMediaItem,
        folderPlaylist: List<RemoteMediaItem>,
        baseUrl: String,
        isSeriesPlaylist: Boolean = false,
        playlistLabel: String? = null,
    ) {
        runOnMain {
            if (!item.isAvailable) {
                val label = item.driveLabel ?: appContext.getString(R.string.external_drive_fallback)
                showBanner(appContext.getString(R.string.banner_file_offline_pc, label))
                return@runOnMain
            }

            // Fast-path: clicking the currently active (or currently opening) remote item resumes cleanly
            if ((currentMediaKey == item.mediaKey || pendingRemoteMediaKey == item.mediaKey) &&
                _state.value.hasMedia &&
                !_state.value.isEnded &&
                _state.value.errorMessage == null
            ) {
                if (currentMediaKey == item.mediaKey && !_state.value.isPlaying) play()
                return@runOnMain
            }

            // Persist & pause previous media A BEFORE clearing/switching to B (`VLC-01`)
            if (_state.value.hasMedia && currentMediaKey.isNotBlank()) {
                persistCurrentProgress(force = true)
                if (mediaPlayer?.isPlaying == true) {
                    runCatching { mediaPlayer?.pause() }
                }
            }

            // Inject Zakiev Bridge TMDB metadata into repository cache so Player UI & side panels show it instantly
            tmdbRepository.putExternalMetadata(folderPlaylist.mapNotNull { it.tmdb })

            val playlistItems = folderPlaylist.map { it.toPlaylistItem(baseUrl) }
            val startIdx = playlistItems.indexOfFirst { it.mediaKey == item.mediaKey }.coerceAtLeast(0)
            val resolvedLabel = playlistLabel?.takeIf { it.isNotBlank() } ?: item.folderName
            val localRec = historyStore.getRecord(item.mediaKey)
            val remoteUpdatedMs = item.progressUpdatedAtSec * 1000L
            val useRemoteResume = ResumePolicy.shouldResume(item.progressPositionMs, item.progressDurationMs) &&
                (localRec == null || (remoteUpdatedMs > 0L && remoteUpdatedMs > localRec.lastPlayedAt))
            val resumeSeekMs = if (useRemoteResume) item.progressPositionMs else null

            // Do NOT overwrite currentMediaKey / currentRemoteItemId until openResolvedMediaOnMain (`VLC-01`),
            // but retain the pending open request so retryCurrentMedia() retries B rather than A (`P1-1`)
            pendingRemoteMediaKey = item.mediaKey
            pendingOpen = {
                openRemoteMedia(
                    item = item,
                    folderPlaylist = folderPlaylist,
                    baseUrl = baseUrl,
                    isSeriesPlaylist = isSeriesPlaylist,
                    playlistLabel = playlistLabel,
                )
            }

            mediaGeneration += 1L
            val gen = mediaGeneration
            openJob?.cancel()
            remoteSubsJob?.cancel()
            playlistJob?.cancel()

            _state.update {
                it.copy(
                    hasMedia = true,
                    mediaKey = item.mediaKey,
                    title = item.displayTitle,
                    isPlaying = false,
                    isBuffering = true,
                    errorMessage = null,
                    folderName = resolvedLabel,
                    playlist = playlistItems,
                    currentPlaylistIndex = startIdx,
                    isSeriesPlaylist = isSeriesPlaylist,
                    chapters = emptyList(),
                    playbackMarkers = DetectedPlaybackMarkers(),
                    sleepTimerEndedPlayback = false,
                )
            }

            openJob = ioScope.launch {
                val safeBaseUrl = remoteServerClient.resolveSafeStreamBaseUrl(baseUrl)
                val streamToken = if (safeBaseUrl != null) remoteServerClient.requestStreamToken(item.id) else null
                if (safeBaseUrl == null || streamToken.isNullOrBlank()) {
                    runOnMain {
                        if (mediaGeneration != gen) return@runOnMain
                        pendingRemoteMediaKey = null
                        // Keep pendingOpen intact so "Retry" retries this failed item (`P1-1`)
                        _state.update {
                            it.copy(
                                isBuffering = false,
                                errorMessage = TvBranding.sanitizeText(
                                    appContext.getString(R.string.err_bridge_auth_expired),
                                    isTvDevice,
                                ),
                            )
                        }
                    }
                    return@launch
                }
                val streamUri = Uri.parse(item.streamUrl(safeBaseUrl, streamToken))
                runOnMain {
                    if (mediaGeneration != gen) return@runOnMain
                    openMedia(
                        uri = streamUri,
                        explicitTitle = item.displayTitle,
                        explicitPath = null,
                        explicitMediaKey = item.mediaKey,
                        explicitPlaylist = playlistItems,
                        explicitPlaylistIndex = startIdx,
                        explicitFolderName = resolvedLabel,
                        explicitIsSeriesPlaylist = isSeriesPlaylist,
                        remoteSubtitleUrls = item.subtitleUrls(baseUrl),
                        remoteSubtitles = item.subtitles,
                        remoteItemId = item.id,
                        initialSeekMs = resumeSeekMs,
                        showResumeBannerOnInitialSeek = resumeSeekMs != null,
                        forceReopen = true,
                    )
                }
            }
        }
    }

    fun openMedia(
        uri: Uri,
        explicitTitle: String? = null,
        explicitPath: String? = null,
        hintWidth: Int = 0,
        hintHeight: Int = 0,
        startFromBeginning: Boolean = false,
        initialSeekMs: Long? = null,
        keepCurrentPlaylist: Boolean = false,
        explicitMediaKey: String? = null,
        explicitPlaylist: List<PlaylistItem>? = null,
        explicitPlaylistIndex: Int = -1,
        explicitFolderName: String? = null,
        explicitIsSeriesPlaylist: Boolean? = null,
        remoteSubtitleUrls: List<Pair<String, String>> = emptyList(),
        remoteSubtitles: List<RemoteSubtitleItem> = emptyList(),
        remoteItemId: String? = null,
        showResumeBannerOnInitialSeek: Boolean = false,
        isFromExternal: Boolean = false,
        forceReopen: Boolean = false,
    ) {
        runOnMain {
            // Fast-path check if caller already supplied the same active healthy media key
            val preKey = explicitMediaKey?.takeIf { it.isNotBlank() } ?: explicitPath?.takeIf { it.isNotBlank() }
            if (!forceReopen &&
                preKey != null &&
                currentMediaKey == preKey &&
                _state.value.hasMedia &&
                !_state.value.isEnded &&
                _state.value.errorMessage == null &&
                !startFromBeginning &&
                initialSeekMs == null
            ) {
                if (!_state.value.isPlaying) play()
                return@runOnMain
            }

            mediaGeneration += 1L
            val gen = mediaGeneration
            openJob?.cancel()
            remoteSubsJob?.cancel()
            playlistJob?.cancel()
            mainHandler.removeCallbacks(refreshTracksRunnable)
            mainHandler.removeCallbacks(restoreTracksRunnable)
            mainHandler.removeCallbacks(coalescedTrackUpdateRunnable)

            // Resolve ContentResolver metadata & sibling subtitles off the Main Thread
            openJob = ioScope.launch {
                val resolvedBase = UriMetaResolver.resolve(
                    context = appContext,
                    uri = uri,
                    explicitTitle = explicitTitle,
                    explicitPath = explicitPath,
                    allowContentDataPath = !isFromExternal,
                )
                val resolved = if (!explicitMediaKey.isNullOrBlank()) {
                    resolvedBase.copy(mediaKey = explicitMediaKey)
                } else {
                    resolvedBase
                }
                // Never scan sibling files for untrusted third-party "Open with" intents
                val siblings = if (isFromExternal) {
                    emptyList()
                } else {
                    SubtitleFinder.findSiblingSubtitles(resolved.filePath)
                }
                // Open content:// ParcelFileDescriptor off the Main thread (`VLC-02`, anti-ANR on cloud providers)
                val isHttp = resolved.uri.scheme.equals("http", ignoreCase = true) ||
                    resolved.uri.scheme.equals("https", ignoreCase = true)
                val safeFilePath = resolved.filePath?.takeIf { !isFromExternal && it.isNotBlank() && !isInsidePrivateAppStorage(it) }
                val needsPfd = !isHttp &&
                    (safeFilePath.isNullOrBlank() || !File(safeFilePath).canRead()) &&
                    !(resolved.uri.scheme == "file" && !resolved.uri.path.isNullOrBlank() && !isInsidePrivateAppStorage(resolved.uri.path!!))
                val preOpenedPfd = if (needsPfd) {
                    runCatching { appContext.contentResolver.openFileDescriptor(resolved.uri, "r") }.getOrNull()
                } else {
                    null
                }

                runOnMain {
                    if (mediaGeneration != gen) {
                        runCatching { preOpenedPfd?.close() }
                        return@runOnMain
                    }
                    openResolvedMediaOnMain(
                        resolved = resolved,
                        siblings = siblings,
                        preOpenedPfd = preOpenedPfd,
                        hintWidth = hintWidth,
                        hintHeight = hintHeight,
                        startFromBeginning = startFromBeginning,
                        initialSeekMs = initialSeekMs,
                        keepCurrentPlaylist = keepCurrentPlaylist,
                        explicitPlaylist = explicitPlaylist,
                        explicitPlaylistIndex = explicitPlaylistIndex,
                        explicitFolderName = explicitFolderName,
                        explicitIsSeriesPlaylist = explicitIsSeriesPlaylist,
                        remoteSubtitleUrls = remoteSubtitleUrls,
                        remoteSubtitles = remoteSubtitles,
                        remoteItemId = remoteItemId,
                        showResumeBannerOnInitialSeek = showResumeBannerOnInitialSeek,
                        isFromExternal = isFromExternal,
                        forceReopen = forceReopen,
                    )
                }
            }
        }
    }

    private fun openResolvedMediaOnMain(
        resolved: fr.zakiev.player.util.ResolvedMediaMeta,
        siblings: List<DiscoveredSubtitle>,
        preOpenedPfd: ParcelFileDescriptor?,
        hintWidth: Int,
        hintHeight: Int,
        startFromBeginning: Boolean,
        initialSeekMs: Long?,
        keepCurrentPlaylist: Boolean,
        explicitPlaylist: List<PlaylistItem>?,
        explicitPlaylistIndex: Int,
        explicitFolderName: String?,
        explicitIsSeriesPlaylist: Boolean?,
        remoteSubtitleUrls: List<Pair<String, String>>,
        remoteSubtitles: List<RemoteSubtitleItem>,
        remoteItemId: String?,
        showResumeBannerOnInitialSeek: Boolean,
        isFromExternal: Boolean,
        forceReopen: Boolean,
    ) {
        val isSameActiveMedia = !forceReopen &&
            currentMediaKey == resolved.mediaKey &&
            _state.value.hasMedia &&
            !_state.value.isEnded &&
            _state.value.errorMessage == null &&
            !startFromBeginning &&
            initialSeekMs == null

        if (isSameActiveMedia) {
            runCatching { preOpenedPfd?.close() }
            if (!_state.value.isPlaying) {
                play()
            }
            return
        }

        // Clear pending open retry lambda now that the media is actually opening (`P1-1`)
        pendingOpen = null

        // Persist previous video's position before switching
        persistCurrentProgress(force = true)

        // If switching away from an existing MediaPlayer on a network stream, retire it on the
        // dedicated teardown executor so a stalled HTTP stop() cannot freeze the UI thread (`VLC-05`).
        val prevWasHttp = currentUri?.scheme?.let {
            it.equals("http", ignoreCase = true) || it.equals("https", ignoreCase = true)
        } == true
        if (prevWasHttp && mediaPlayer != null) {
            val oldPlayer = mediaPlayer
            val oldPfd = activePfd
            if (isLayoutAttachedToPlayer) {
                runCatching { oldPlayer?.detachViews() }
                isLayoutAttachedToPlayer = false
            }
            oldPlayer?.setEventListener(null)
            mediaPlayer = null
            activePfd = null
            vlcTeardownExecutor.execute {
                runCatching {
                    oldPlayer?.stop()
                    oldPlayer?.media = null
                    oldPlayer?.release()
                }
                runCatching { oldPfd?.close() }
            }
        } else if (mediaPlayer != null) {
            // Stop native LibVLC playback and detach Media BEFORE closing active ParcelFileDescriptor
            runCatching {
                mediaPlayer?.stop()
                mediaPlayer?.media = null
            }
            closeActivePfd()
        }

        val player = ensurePlayerInitialized()
        val vlc = libVlc ?: run {
            runCatching { preOpenedPfd?.close() }
            return
        }

        pendingRemoteMediaKey = null
        currentUri = resolved.uri
        currentFilePath = resolved.filePath
        currentMediaKey = resolved.mediaKey
        currentTitle = resolved.title
        currentRemoteItemId = remoteItemId
        currentRemoteSubtitles = remoteSubtitles
        currentIsFromExternal = isFromExternal
        currentHintWidth = hintWidth
        currentHintHeight = hintHeight

        val savedRecord = historyStore.getRecord(resolved.mediaKey)
        pendingResumePositionMs = when {
            initialSeekMs != null -> initialSeekMs.coerceAtLeast(0L)
            startFromBeginning -> 0L
            else -> ResumePolicy.computeResumePosition(savedRecord)
        }
        pendingSavedAudioTrackId = savedRecord?.audioTrackId
        pendingSavedSubtitleTrackId = savedRecord?.subtitleTrackId
        pendingSavedSubtitleDelayMs = savedRecord?.subtitleDelayMs ?: 0L
        hasAppliedInitialRestore = false
        hasEnteredPlayingForCurrentMedia = false
        awaitingInitialSeekCompletion = pendingResumePositionMs > 0L
        hasRestoredTracksForCurrentMedia = false
        hasAppliedPreferredAudio = false
        hasAutoSelectedSiblingSub = false
        lastChaptersLoadedForDurationMs = -1L
        needsVideoSurfaceRefreshOnReattach = false
        pendingPostReattachFrameRefresh = false
        sawVoutLossDuringPlayback = false
        lastKnownVideoTrackId = null
        mainHandler.removeCallbacks(postReattachFrameRefreshRunnable)
        externalSubtitleNames.clear()
        loadedRemoteSubtitleDisplayNames.clear()
        normalSpeed = 1.0f

        discoveredSiblingSubtitles = siblings
        discoveredSiblingSubtitles.forEach { externalSubtitleNames += it.displayName }

        val media = createConfiguredMedia(vlc, resolved.uri, resolved.filePath, isFromExternal, preOpenedPfd)
        if (media == null) {
            _state.update {
                it.copy(
                    hasMedia = false,
                    errorMessage = appContext.getString(R.string.err_cannot_open_video),
                )
            }
            return
        }

        // Guarantee native Media release even if addSlave or player.media throws
        try {
            discoveredSiblingSubtitles.forEachIndexed { index, sub ->
                val priority = if (index == 0) 4 else 2
                media.addSlave(
                    IMedia.Slave(
                        IMedia.Slave.Type.Subtitle,
                        priority,
                        Uri.fromFile(sub.file).toString(),
                    )
                )
            }
            player.media = media
        } finally {
            runCatching { media.release() }
        }

        _zoomFactor.value = VideoZoomMath.MIN_MANUAL_ZOOM
        player.videoScale = _state.value.scaleMode.toVlcScaleType()
        player.rate = normalSpeed
        player.volume = 100

        val initialDuration = savedRecord?.durationMs ?: 0L
        _progress.value = PlaybackProgress(
            positionMs = pendingResumePositionMs,
            durationMs = initialDuration,
        )

        val hasHintDims = hintWidth > 0 && hintHeight > 0
        _state.update {
            it.copy(
                hasMedia = true,
                mediaKey = resolved.mediaKey,
                title = resolved.title,
                uriString = NetBounds.stripQueryAndFragmentIfHttp(resolved.uri.toString()),
                filePath = resolved.filePath,
                isPlaying = false,
                isBuffering = true,
                isEnded = false,
                positionMs = pendingResumePositionMs,
                durationMs = initialDuration,
                videoWidth = if (hasHintDims) hintWidth else 16,
                videoHeight = if (hasHintDims) hintHeight else 9,
                hasKnownVideoDimensions = hasHintDims,
                playbackSpeed = normalSpeed,
                isTempFastSpeed = false,
                manualZoomFactor = VideoZoomMath.MIN_MANUAL_ZOOM,
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                activeAudioTrackId = -1,
                activeSubtitleTrackId = -1,
                subtitleDelayMs = pendingSavedSubtitleDelayMs,
                folderName = explicitFolderName ?: if (keepCurrentPlaylist) it.folderName else "",
                playlist = explicitPlaylist ?: if (keepCurrentPlaylist) it.playlist else emptyList(),
                currentPlaylistIndex = when {
                    explicitPlaylist != null -> explicitPlaylistIndex
                    keepCurrentPlaylist -> it.currentPlaylistIndex
                    else -> -1
                },
                isSeriesPlaylist = explicitIsSeriesPlaylist ?: if (keepCurrentPlaylist) it.isSeriesPlaylist else false,
                chapters = emptyList(),
                playbackMarkers = DetectedPlaybackMarkers(),
                sleepTimerEndedPlayback = false,
                resumedFromMs = pendingResumePositionMs.takeIf { pos ->
                    pos > 0L && (initialSeekMs == null || showResumeBannerOnInitialSeek)
                },
                errorMessage = null,
            )
        }

        if (pendingResumePositionMs > 0L && (initialSeekMs == null || showResumeBannerOnInitialSeek)) {
            scheduleResumeBannerClear()
        }

        if (discoveredSiblingSubtitles.isNotEmpty()) {
            val count = discoveredSiblingSubtitles.size
            val label = if (count == 1) {
                appContext.getString(R.string.banner_sub_detected_one, discoveredSiblingSubtitles.first().displayName)
            } else {
                appContext.getString(R.string.banner_sub_detected_many, count)
            }
            showBanner(label)
        }

        when (requestAudioFocus()) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                registerNoisyReceiver()
                PlaybackService.startOrUpdate(appContext)
                player.play()
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                resumeAfterTransientFocusLoss = true
                PlaybackService.startOrUpdate(appContext)
                _state.update { it.copy(isPlaying = false, isBuffering = false) }
            }
            else -> {
                _state.update { it.copy(isPlaying = false, isBuffering = false) }
            }
        }

        val activeGen = mediaGeneration
        // Fetch remote sibling subtitles from PC server asynchronously if present
        val effectiveRemoteSubUrls = if (remoteSubtitleUrls.isNotEmpty()) {
            remoteSubtitleUrls
        } else if (!remoteItemId.isNullOrBlank() && remoteSubtitles.isNotEmpty()) {
            val base = remoteServerClient.config.value.baseUrl.trimEnd('/')
            if (base.isNotBlank()) remoteSubtitles.map { it.name to "$base/api/subtitles/$remoteItemId/${it.index}" } else emptyList()
        } else {
            emptyList()
        }
        if (effectiveRemoteSubUrls.isNotEmpty()) {
            val activeKeyForSubs = resolved.mediaKey
            remoteSubsJob = ioScope.launch {
                effectiveRemoteSubUrls.forEachIndexed { idx, (subName, subUrl) ->
                    val cached = remoteServerClient.downloadRemoteSubtitleToCache(subUrl, subName)
                    if (cached != null) {
                        runOnMain {
                            if (mediaGeneration == activeGen && currentMediaKey == activeKeyForSubs) {
                                externalSubtitleNames += cached.name
                                externalSubtitleNames += subName
                                loadedRemoteSubtitleDisplayNames += subName
                                // Auto-select first remote subtitle unless user explicitly disabled subtitles (-1)
                                val shouldSelect = idx == 0 &&
                                    (pendingSavedSubtitleTrackId == null || pendingSavedSubtitleTrackId != -1) &&
                                    (mediaPlayer?.spuTrack == -1)
                                mediaPlayer?.addSlave(
                                    IMedia.Slave.Type.Subtitle,
                                    Uri.fromFile(cached),
                                    shouldSelect,
                                )
                                mainHandler.removeCallbacks(refreshTracksRunnable)
                                mainHandler.postDelayed(refreshTracksRunnable, 250L)
                                if (pendingSavedSubtitleTrackId != null && pendingSavedSubtitleTrackId != -1) {
                                    mainHandler.removeCallbacks(restoreTracksRunnable)
                                    mainHandler.postDelayed(restoreTracksRunnable, 350L)
                                }
                            }
                        }
                    }
                }
            }
        }

        val isHttpStream = resolved.uri.scheme.equals("http", ignoreCase = true) ||
            resolved.uri.scheme.equals("https", ignoreCase = true)

        if (!isHttpStream && !isFromExternal) {
            val folderHint = resolved.filePath?.let { File(it).parentFile?.name }
            tmdbRepository.prefetchAsync(
                mediaKey = resolved.mediaKey,
                fileNameOrTitle = resolved.filePath?.let { File(it).name } ?: resolved.title,
                folderName = folderHint,
            )
        }

        if (explicitPlaylist != null) {
            // Playlist already supplied (e.g. PC server folder/series)
        } else if (keepCurrentPlaylist) {
            _state.update { cur ->
                val idx = cur.playlist.indexOfFirst {
                    it.mediaKey == resolved.mediaKey || it.uri == resolved.uri
                }
                if (idx >= 0) cur.copy(currentPlaylistIndex = idx) else cur
            }
        } else if (!isHttpStream && !isFromExternal) {
            val targetKey = resolved.mediaKey
            playlistJob = ioScope.launch {
                val resolvedPlaylist = playlistResolver.resolve(
                    currentMediaKey = resolved.mediaKey,
                    currentUri = resolved.uri,
                    currentTitle = resolved.title,
                    currentFilePath = resolved.filePath,
                )
                runOnMain {
                    if (mediaGeneration == activeGen && currentMediaKey == targetKey) {
                        _state.update {
                            it.copy(
                                folderName = resolvedPlaylist.folderName,
                                playlist = resolvedPlaylist.items,
                                currentPlaylistIndex = resolvedPlaylist.currentIndex,
                                isSeriesPlaylist = resolvedPlaylist.isSeries,
                            )
                        }
                    }
                }
                // Prefetch TMDB info for current + upcoming items in the folder
                val startIdx = (resolvedPlaylist.currentIndex - 1).coerceAtLeast(0)
                val endIdx = (resolvedPlaylist.currentIndex + 10).coerceAtMost(resolvedPlaylist.items.lastIndex)
                for (i in startIdx..endIdx) {
                    val item = resolvedPlaylist.items[i]
                    tmdbRepository.prefetchAsync(
                        mediaKey = item.mediaKey,
                        fileNameOrTitle = item.displayName,
                        folderName = item.folderName.ifBlank { resolvedPlaylist.folderName },
                    )
                }
            }
        }
    }

    fun playPlaylistIndex(index: Int) {
        runOnMain {
            val list = _state.value.playlist
            val item: PlaylistItem = list.getOrNull(index) ?: return@runOnMain
            if (!item.isAvailable) {
                val label = item.driveLabel ?: appContext.getString(R.string.external_drive_fallback)
                showBanner(appContext.getString(R.string.banner_offline_pc, label))
                return@runOnMain
            }
            if (index == _state.value.currentPlaylistIndex && !_state.value.isEnded && _state.value.errorMessage == null) {
                return@runOnMain
            }
            pendingOpen = null
            val remoteId = item.remoteItemId
            if (!remoteId.isNullOrBlank()) {
                val baseUrl = remoteServerClient.config.value.baseUrl
                if (baseUrl.isBlank()) {
                    showBanner(TvBranding.sanitizeText(appContext.getString(R.string.banner_bridge_not_connected), isTvDevice))
                    return@runOnMain
                }
                pendingOpen = { playPlaylistIndex(index) }
                mediaGeneration += 1L
                val gen = mediaGeneration
                openJob?.cancel()
                _state.update { it.copy(isBuffering = true, errorMessage = null) }
                openJob = ioScope.launch {
                    val safeBaseUrl = remoteServerClient.resolveSafeStreamBaseUrl(baseUrl)
                    val token = if (safeBaseUrl != null) remoteServerClient.requestStreamToken(remoteId) else null
                    if (safeBaseUrl == null || token.isNullOrBlank()) {
                        runOnMain {
                            if (mediaGeneration != gen) return@runOnMain
                            _state.update {
                                it.copy(
                                    isBuffering = false,
                                    errorMessage = TvBranding.sanitizeText(
                                        appContext.getString(R.string.err_bridge_session_expired),
                                        isTvDevice,
                                    ),
                                )
                            }
                        }
                        return@launch
                    }
                    val streamUri = Uri.parse("${safeBaseUrl.trimEnd('/')}/api/stream/$remoteId?token=${java.net.URLEncoder.encode(token, "UTF-8")}")
                    val freshSubUrls = if (item.remoteSubtitles.isNotEmpty()) {
                        item.remoteSubtitles.map { s -> s.name to "${baseUrl.trimEnd('/')}/api/subtitles/$remoteId/${s.index}" }
                    } else {
                        item.remoteSubtitleUrls
                    }
                    val localRec = historyStore.getRecord(item.mediaKey)
                    val remoteUpdatedMs = item.remoteProgressUpdatedAtSec * 1000L
                    val remoteResumeMs = if (ResumePolicy.shouldResume(item.remoteProgressPositionMs, item.remoteProgressDurationMs) &&
                        (localRec == null || (remoteUpdatedMs > 0L && remoteUpdatedMs > localRec.lastPlayedAt))
                    ) {
                        item.remoteProgressPositionMs
                    } else {
                        null
                    }
                    runOnMain {
                        if (mediaGeneration != gen) return@runOnMain
                        _state.update { it.copy(currentPlaylistIndex = index) }
                        openMedia(
                            uri = streamUri,
                            explicitTitle = item.title,
                            explicitPath = null,
                            explicitMediaKey = item.mediaKey,
                            keepCurrentPlaylist = true,
                            remoteSubtitleUrls = freshSubUrls,
                            remoteSubtitles = item.remoteSubtitles,
                            remoteItemId = remoteId,
                            initialSeekMs = remoteResumeMs,
                            showResumeBannerOnInitialSeek = remoteResumeMs != null,
                            forceReopen = true,
                        )
                    }
                }
            } else {
                openMedia(
                    uri = item.uri,
                    explicitTitle = item.title,
                    explicitPath = item.filePath,
                    explicitMediaKey = item.mediaKey,
                    keepCurrentPlaylist = true,
                    remoteSubtitleUrls = item.remoteSubtitleUrls,
                    remoteItemId = null,
                    forceReopen = true,
                )
            }
        }
    }

    fun playNextInPlaylist(): Boolean {
        val nextIdx = _state.value.nextAvailablePlaylistIndex ?: return false
        playPlaylistIndex(nextIdx)
        return true
    }

    fun playPreviousInPlaylist(): Boolean {
        val current = _state.value
        val currentPos = _progress.value.positionMs
        val prevIdx = current.previousAvailablePlaylistIndex
        // If more than 5s in, restart current episode; otherwise jump to previous available episode
        if (currentPos > 5_000L || prevIdx == null) {
            seekTo(0L, fast = false)
            if (!current.isPlaying) play()
            return true
        }
        playPlaylistIndex(prevIdx)
        return true
    }

    fun retryCurrentMedia() {
        runOnMain {
            pendingOpen?.let { retry ->
                retry()
                return@runOnMain
            }
            val pos = _progress.value.positionMs.takeIf { it > 2_000L }
            reopenCurrentMedia(startFromBeginning = pos == null, initialSeekMs = pos)
        }
    }

    private fun reopenCurrentMedia(startFromBeginning: Boolean, initialSeekMs: Long?) {
        val remoteId = currentRemoteItemId
        if (!remoteId.isNullOrBlank()) {
            val baseUrl = remoteServerClient.config.value.baseUrl.trimEnd('/')
            if (baseUrl.isBlank()) {
                _state.update {
                    it.copy(
                        isBuffering = false,
                        errorMessage = TvBranding.sanitizeText(
                            appContext.getString(R.string.banner_bridge_not_connected),
                            isTvDevice,
                        ),
                    )
                }
                return
            }
            val savedKey = currentMediaKey.ifBlank { "remote:$remoteId" }
            val savedTitle = currentTitle
            val savedSubs = currentRemoteSubtitles
            mediaGeneration += 1L
            val gen = mediaGeneration
            openJob?.cancel()
            _state.update { it.copy(isBuffering = true, errorMessage = null, isEnded = false) }
            openJob = ioScope.launch {
                val safeBaseUrl = remoteServerClient.resolveSafeStreamBaseUrl(baseUrl)
                val token = if (safeBaseUrl != null) remoteServerClient.requestStreamToken(remoteId) else null
                if (safeBaseUrl == null || token.isNullOrBlank()) {
                    runOnMain {
                        if (mediaGeneration != gen) return@runOnMain
                        _state.update {
                            it.copy(
                                isBuffering = false,
                                errorMessage = TvBranding.sanitizeText(
                                    appContext.getString(R.string.err_bridge_auth_expired),
                                    isTvDevice,
                                ),
                            )
                        }
                    }
                    return@launch
                }
                val freshUri = Uri.parse("${safeBaseUrl.trimEnd('/')}/api/stream/$remoteId?token=${java.net.URLEncoder.encode(token, "UTF-8")}")
                val freshSubUrls = savedSubs.map { s -> s.name to "$baseUrl/api/subtitles/$remoteId/${s.index}" }
                runOnMain {
                    if (mediaGeneration != gen) return@runOnMain
                    openMedia(
                        uri = freshUri,
                        explicitTitle = savedTitle,
                        explicitPath = null,
                        explicitMediaKey = savedKey,
                        startFromBeginning = startFromBeginning,
                        initialSeekMs = initialSeekMs,
                        keepCurrentPlaylist = true,
                        remoteSubtitleUrls = freshSubUrls,
                        remoteSubtitles = savedSubs,
                        remoteItemId = remoteId,
                        forceReopen = true,
                    )
                }
            }
            return
        }

        val uri = currentUri ?: return
        openMedia(
            uri = uri,
            explicitTitle = currentTitle.takeIf { it.isNotBlank() },
            explicitPath = currentFilePath,
            hintWidth = currentHintWidth,
            hintHeight = currentHintHeight,
            explicitMediaKey = currentMediaKey.takeIf { it.isNotBlank() },
            startFromBeginning = startFromBeginning,
            initialSeekMs = initialSeekMs,
            keepCurrentPlaylist = true,
            isFromExternal = currentIsFromExternal,
            forceReopen = true,
        )
    }

    private fun isInsidePrivateAppStorage(rawPath: String): Boolean {
        val canonical = runCatching { File(rawPath).canonicalPath }.getOrNull() ?: return true
        val blockedDirs = buildList {
            appContext.applicationInfo?.dataDir?.let { add(it) }
            appContext.filesDir?.let { add(it.path) }
            appContext.cacheDir?.let { add(it.path) }
            appContext.codeCacheDir?.let { add(it.path) }
            appContext.noBackupFilesDir?.let { add(it.path) }
        }.mapNotNull { runCatching { File(it).canonicalPath }.getOrNull() }
        return blockedDirs.any { dir ->
            canonical == dir || canonical.startsWith("$dir${File.separator}")
        }
    }

    private fun createConfiguredMedia(
        vlc: LibVLC,
        uri: Uri,
        filePath: String?,
        isFromExternal: Boolean = false,
        preOpenedPfd: ParcelFileDescriptor? = null,
    ): Media? {
        var media: Media? = null
        return try {
            val isHttp = uri.scheme.equals("http", ignoreCase = true) ||
                uri.scheme.equals("https", ignoreCase = true)
            val safeFilePath = filePath?.takeIf { !isFromExternal && it.isNotBlank() && !isInsidePrivateAppStorage(it) }
            media = when {
                isHttp -> {
                    runCatching { preOpenedPfd?.close() }
                    Media(vlc, uri)
                }
                !safeFilePath.isNullOrBlank() && File(safeFilePath).canRead() -> {
                    runCatching { preOpenedPfd?.close() }
                    Media(vlc, safeFilePath)
                }
                uri.scheme == "file" && !uri.path.isNullOrBlank() && !isInsidePrivateAppStorage(uri.path!!) -> {
                    runCatching { preOpenedPfd?.close() }
                    Media(vlc, uri.path!!)
                }
                else -> {
                    val pfd = preOpenedPfd ?: return null
                    activePfd = pfd
                    Media(vlc, pfd.fileDescriptor)
                }
            }
            media.setHWDecoderEnabled(true, false)
            if (isHttp) {
                media.addOption(":network-caching=450")
                media.addOption(":http-reconnect")
            } else {
                media.addOption(":file-caching=150")
            }
            media.addOption(":input-fast-seek")
            media.addOption(":avcodec-fast")
            media
        } catch (_: Throwable) {
            runCatching { media?.release() }
            if (activePfd == null) {
                runCatching { preOpenedPfd?.close() }
            }
            closeActivePfd()
            null
        }
    }

    fun attachVideoLayout(layout: VLCVideoLayout) {
        runOnMain {
            if (attachedLayout === layout && isLayoutAttachedToPlayer && mediaPlayer != null) return@runOnMain
            attachedLayout?.removeOnLayoutChangeListener(layoutBoundsChangeListener)
            if (attachedLayout != null && isLayoutAttachedToPlayer) {
                runCatching { mediaPlayer?.detachViews() }
                isLayoutAttachedToPlayer = false
            }
            attachedLayout = layout
            layout.addOnLayoutChangeListener(layoutBoundsChangeListener)
            val player = mediaPlayer ?: if (_state.value.hasMedia) ensurePlayerInitialized() else return@runOnMain
            if (!isLayoutAttachedToPlayer) {
                player.attachViews(layout, null, true, false)
                player.videoScale = _state.value.scaleMode.toVlcScaleType()
                isLayoutAttachedToPlayer = true
            }
            updateVideoDimensions()
            if (needsVideoSurfaceRefreshOnReattach && _state.value.hasMedia && !_state.value.isEnded) {
                needsVideoSurfaceRefreshOnReattach = false
                schedulePostReattachFrameRefresh(220L)
            }
            if (!isInPipMode && _zoomFactor.value > 1.001f) {
                mainHandler.removeCallbacks(reapplyZoomRunnable)
                mainHandler.post(reapplyZoomRunnable)
            }
        }
    }

    fun detachVideoLayout(layout: VLCVideoLayout) {
        runOnMain {
            if (attachedLayout !== layout) return@runOnMain
            mainHandler.removeCallbacks(reapplyZoomRunnable)
            mainHandler.removeCallbacks(postReattachFrameRefreshRunnable)
            pendingPostReattachFrameRefresh = false
            layout.removeOnLayoutChangeListener(layoutBoundsChangeListener)
            attachedLayout = null
            if (_state.value.hasMedia && !_state.value.isEnded) {
                needsVideoSurfaceRefreshOnReattach = true
                mediaPlayer?.videoTrack?.takeIf { it != -1 }?.let { lastKnownVideoTrackId = it }
            }
            if (isLayoutAttachedToPlayer) {
                runCatching { mediaPlayer?.detachViews() }
                isLayoutAttachedToPlayer = false
            }
            persistCurrentProgress(force = true)
        }
    }

    fun play() {
        runOnMain {
            val player = mediaPlayer ?: return@runOnMain
            if (!_state.value.hasMedia) return@runOnMain
            if (_state.value.isEnded) {
                reopenCurrentMedia(startFromBeginning = true, initialSeekMs = null)
                return@runOnMain
            }
            // Check AudioFocus result before starting playback (`VLC-06`)
            when (requestAudioFocus()) {
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                    resumeAfterTransientFocusLoss = false
                    registerNoisyReceiver()
                    PlaybackService.startOrUpdate(appContext)
                    player.play()
                }
                AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                    resumeAfterTransientFocusLoss = true
                }
                else -> {
                    // Focus denied: do not force playback
                }
            }
        }
    }

    /** Called by PlaybackService if Android 12+ denied background FGS promotion (`SVC-02`). */
    fun pauseFromFgsDenied() {
        runOnMain {
            resumeAfterTransientFocusLoss = false
            pause(abandonFocus = true)
        }
    }

    /** Stops active playback if it is streaming from Zakiev Bridge (called on disconnect, `NET-06`). */
    fun stopIfRemotePlayback() {
        runOnMain {
            if (!currentRemoteItemId.isNullOrBlank() ||
                currentMediaKey.startsWith("remote:") ||
                pendingRemoteMediaKey != null
            ) {
                stopAndClose()
            }
        }
    }

    fun pause(abandonFocus: Boolean = true) {
        runOnMain {
            val player = mediaPlayer ?: return@runOnMain
            if (player.isPlaying) {
                player.pause()
            }
            if (abandonFocus) {
                abandonAudioFocus()
            }
            unregisterNoisyReceiver()
            persistCurrentProgress(force = true)
            _state.update { it.copy(isPlaying = false, isTempFastSpeed = false) }
        }
    }

    fun togglePlayPause() {
        runOnMain {
            if (_state.value.isPlaying) {
                pause()
            } else {
                play()
            }
        }
    }

    fun seekTo(targetMs: Long, fast: Boolean = false) {
        runOnMain {
            val player = mediaPlayer ?: return@runOnMain
            if (!_state.value.hasMedia) return@runOnMain
            val duration = _progress.value.durationMs.takeIf { it > 0L } ?: _state.value.durationMs
            val clamped = if (duration > 0L) targetMs.coerceIn(0L, duration) else targetMs.coerceAtLeast(0L)

            if (_state.value.isEnded) {
                reopenCurrentMedia(startFromBeginning = false, initialSeekMs = clamped)
                return@runOnMain
            }

            lastSeekElapsedMs = SystemClock.elapsedRealtime()
            _progress.value = PlaybackProgress(positionMs = clamped, durationMs = duration)
            _state.update { it.copy(positionMs = clamped, isEnded = false) }
            runCatching {
                player.setTime(clamped, fast)
            }.onFailure {
                player.time = clamped
            }
            if (!fast) {
                persistCurrentProgress(force = true)
            }
        }
    }

    fun seekBy(deltaMs: Long, fast: Boolean = true) {
        runOnMain {
            val currentPos = _progress.value.positionMs
            seekTo(currentPos + deltaMs, fast = fast)
        }
    }

    fun restartFromBeginning() {
        runOnMain {
            _state.update { it.copy(resumedFromMs = null) }
            seekTo(0L, fast = false)
            if (!_state.value.isPlaying) play()
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        runOnMain {
            val clamped = speed.coerceIn(0.25f, 3.0f)
            normalSpeed = clamped
            if (!_state.value.isTempFastSpeed) {
                mediaPlayer?.rate = clamped
            }
            _state.update { it.copy(playbackSpeed = clamped) }
        }
    }

    fun setTempFastSpeed(active: Boolean) {
        runOnMain {
            val player = mediaPlayer ?: return@runOnMain
            if (!_state.value.hasMedia) return@runOnMain
            if (_state.value.isTempFastSpeed == active) return@runOnMain
            player.rate = if (active) 2.0f else normalSpeed
            _state.update { it.copy(isTempFastSpeed = active) }
        }
    }

    fun selectAudioTrack(trackId: Int) {
        runOnMain {
            val player = mediaPlayer ?: return@runOnMain
            hasAppliedPreferredAudio = true
            player.audioTrack = trackId
            refreshTracks()
            if (currentMediaKey.isNotBlank()) {
                ioScope.launch {
                    historyStore.updateTrackPreferences(currentMediaKey, audioTrackId = trackId)
                }
            }
        }
    }

    fun selectSubtitleTrack(trackId: Int) {
        runOnMain {
            val player = mediaPlayer ?: return@runOnMain
            player.spuTrack = trackId
            refreshTracks()
            if (currentMediaKey.isNotBlank()) {
                ioScope.launch {
                    historyStore.updateTrackPreferences(currentMediaKey, subtitleTrackId = trackId)
                }
            }
        }
    }

    fun toggleSubtitlesQuick() {
        runOnMain {
            val currentState = _state.value
            val tracks = currentState.subtitleTracks.filter { it.id != -1 }
            if (tracks.isEmpty()) {
                showBanner(appContext.getString(R.string.banner_no_subtitles))
                return@runOnMain
            }
            if (currentState.activeSubtitleTrackId != -1) {
                selectSubtitleTrack(-1)
                showBanner(appContext.getString(R.string.banner_subtitles_disabled))
            } else {
                val target = tracks.first()
                selectSubtitleTrack(target.id)
                showBanner(appContext.getString(R.string.banner_subtitles_selected, target.name))
            }
        }
    }

    fun adjustSubtitleDelay(deltaMs: Long) {
        setSubtitleDelayMs(_state.value.subtitleDelayMs + deltaMs)
    }

    fun setSubtitleDelayMs(delayMs: Long) {
        runOnMain {
            val clamped = delayMs.coerceIn(-30_000L, 30_000L)
            mediaPlayer?.spuDelay = clamped * 1000L
            _state.update { it.copy(subtitleDelayMs = clamped) }
            if (currentMediaKey.isNotBlank()) {
                ioScope.launch {
                    historyStore.updateTrackPreferences(currentMediaKey, subtitleDelayMs = clamped)
                }
            }
        }
    }

    fun loadExternalSubtitle(uri: Uri) {
        ioScope.launch {
            val cached = SubtitleFinder.copySubtitleUriToCache(appContext, uri)
            runOnMain {
                if (cached == null) {
                    showBanner(appContext.getString(R.string.banner_sub_load_failed))
                    return@runOnMain
                }
                externalSubtitleNames += cached.name
                val added = mediaPlayer?.addSlave(
                    IMedia.Slave.Type.Subtitle,
                    Uri.fromFile(cached),
                    true,
                ) ?: false
                if (added) {
                    showBanner(appContext.getString(R.string.banner_sub_loaded, cached.name))
                    mainHandler.removeCallbacks(refreshTracksRunnable)
                    mainHandler.postDelayed(refreshTracksRunnable, 250L)
                } else {
                    showBanner(appContext.getString(R.string.banner_sub_unsupported))
                }
            }
        }
    }

    fun setScaleMode(mode: VideoScaleMode, showFeedback: Boolean = true) {
        runOnMain {
            mainHandler.removeCallbacks(reapplyZoomRunnable)
            _zoomFactor.value = VideoZoomMath.MIN_MANUAL_ZOOM
            mediaPlayer?.videoScale = mode.toVlcScaleType()
            _state.update { it.copy(scaleMode = mode, manualZoomFactor = VideoZoomMath.MIN_MANUAL_ZOOM) }
            if (showFeedback) {
                showBanner(appContext.getString(R.string.banner_scale_mode, appContext.getString(mode.labelRes)))
            }
        }
    }

    fun cycleScaleMode() {
        setScaleMode(_state.value.scaleMode.next(), showFeedback = true)
    }

    fun setManualZoomEnabled(enabled: Boolean, showFeedback: Boolean = true) {
        runOnMain {
            playerPreferencesStore.setManualZoomEnabled(enabled)
            _state.update { it.copy(manualZoomEnabled = enabled) }
            if (!enabled && _zoomFactor.value > 1.001f) {
                val targetMode = if (_zoomFactor.value >= 1.12f) VideoScaleMode.FILL else VideoScaleMode.FIT
                setScaleMode(targetMode, showFeedback = false)
            }
            if (showFeedback) {
                showBanner(
                    if (enabled) appContext.getString(R.string.banner_manual_zoom_on)
                    else appContext.getString(R.string.banner_manual_zoom_off)
                )
            }
        }
    }

    fun setPipMode(inPip: Boolean) {
        runOnMain {
            if (isInPipMode == inPip) return@runOnMain
            isInPipMode = inPip
            val player = mediaPlayer ?: return@runOnMain
            if (inPip) {
                mainHandler.removeCallbacks(reapplyZoomRunnable)
                if (_zoomFactor.value > 1.001f || _state.value.scaleMode != VideoScaleMode.FIT) {
                    player.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                }
            } else {
                val z = _zoomFactor.value
                if (z > 1.001f) {
                    player.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                    mainHandler.removeCallbacks(reapplyZoomRunnable)
                    mainHandler.post(reapplyZoomRunnable)
                } else {
                    player.videoScale = _state.value.scaleMode.toVlcScaleType()
                }
            }
        }
    }

    fun getCurrentAutoFillZoomFactor(): Float {
        val (sw, sh) = getSurfaceContainerSize() ?: return VideoZoomMath.MIN_MANUAL_ZOOM
        val (vw, vh) = getEffectiveVideoDisplaySize() ?: return VideoZoomMath.MIN_MANUAL_ZOOM
        return VideoZoomMath.computeAutoFillZoomFactor(sw, sh, vw, vh)
    }

    fun beginManualPinchZoom(): Float {
        val existing = _zoomFactor.value
        if (existing > 1.001f) return existing
        if (_state.value.scaleMode == VideoScaleMode.FILL) {
            return getCurrentAutoFillZoomFactor()
        }
        return VideoZoomMath.MIN_MANUAL_ZOOM
    }

    fun updateManualPinchZoom(rawZoom: Float) {
        runOnMain {
            if (isInPipMode) return@runOnMain
            val prevZoom = _zoomFactor.value
            val clamped = VideoZoomMath.clampManualZoom(rawZoom)
            _zoomFactor.value = clamped
            if (_state.value.scaleMode != VideoScaleMode.FIT) {
                _state.update { it.copy(scaleMode = VideoScaleMode.FIT) }
                mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
            }
            if (clamped <= 1.001f) {
                if (prevZoom > 1.001f) {
                    mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                }
            } else {
                applyManualZoomInternal(clamped)
            }
        }
    }

    fun endManualPinchZoom(rawZoom: Float) {
        runOnMain {
            if (isInPipMode) return@runOnMain
            val snapped = VideoZoomMath.snapManualZoomOnEnd(rawZoom)
            _zoomFactor.value = snapped
            _state.update { it.copy(scaleMode = VideoScaleMode.FIT, manualZoomFactor = snapped) }
            if (snapped <= 1.001f) {
                mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
            } else {
                applyManualZoomInternal(snapped)
            }
        }
    }

    fun resetManualZoom(showFeedback: Boolean = true) {
        setScaleMode(VideoScaleMode.FIT, showFeedback = false)
        if (showFeedback) {
            showBanner(appContext.getString(R.string.banner_zoom_reset))
        }
    }

    private fun getSurfaceContainerSize(): Pair<Int, Int>? {
        val layout = attachedLayout ?: return null
        val frame = findSurfaceFrame(layout)
        val w = frame.width.takeIf { it > 0 } ?: layout.width
        val h = frame.height.takeIf { it > 0 } ?: layout.height
        return if (w > 0 && h > 0) w to h else null
    }

    private fun findSurfaceFrame(layout: VLCVideoLayout): FrameLayout {
        for (i in 0 until layout.childCount) {
            val child = layout.getChildAt(i)
            if (child is FrameLayout) return child
        }
        return layout
    }

    private fun findVideoSurfaceView(layout: VLCVideoLayout): SurfaceView? {
        val frame = findSurfaceFrame(layout)
        for (i in 0 until frame.childCount) {
            val child = frame.getChildAt(i)
            if (child is SurfaceView) return child
        }
        return null
    }

    private fun getEffectiveVideoDisplaySize(): Pair<Int, Int>? {
        val track = mediaPlayer?.currentVideoTrack
        if (track != null && track.width > 0 && track.height > 0) {
            val isRotated = when (track.orientation) {
                IMedia.VideoTrack.Orientation.LeftTop,
                IMedia.VideoTrack.Orientation.LeftBottom,
                IMedia.VideoTrack.Orientation.RightTop,
                IMedia.VideoTrack.Orientation.RightBottom -> true
                else -> false
            }
            VideoZoomMath.computeDisplayDimensions(
                rawWidth = track.width,
                rawHeight = track.height,
                sarNum = track.sarNum,
                sarDen = track.sarDen,
                isRotated90Or270 = isRotated,
            )?.let { return it }
        }
        val s = _state.value
        return if (s.hasKnownVideoDimensions && s.videoWidth > 0 && s.videoHeight > 0) {
            s.videoWidth to s.videoHeight
        } else {
            null
        }
    }

    private fun applyManualZoomInternal(zoomFactor: Float) {
        val player = mediaPlayer ?: return
        val layout = attachedLayout ?: return
        if (isInPipMode) return

        val (sw, sh) = getSurfaceContainerSize() ?: return
        val (vw, vh) = getEffectiveVideoDisplaySize() ?: return
        val clamped = VideoZoomMath.clampManualZoom(zoomFactor)

        val videoSurface = findVideoSurfaceView(layout)
        val lp = videoSurface?.layoutParams

        if (videoSurface == null || lp == null || lp.width <= 0 || lp.height <= 0) {
            // Path A (OpenGL ES2 MATCH_PARENT surface — standard Android hardware path)
            val vlcScale = VideoZoomMath.computeVlcScaleForManualZoom(
                surfaceWidth = sw,
                surfaceHeight = sh,
                videoDisplayWidth = vw,
                videoDisplayHeight = vh,
                manualZoomFactor = clamped,
            ) ?: return
            player.aspectRatio = null
            player.scale = vlcScale
        } else {
            // Path B (Direct SurfaceView layout sizing fallback)
            val (targetW, targetH) = VideoZoomMath.computeSurfaceSizeForManualZoom(
                surfaceWidth = sw,
                surfaceHeight = sh,
                videoDisplayWidth = vw,
                videoDisplayHeight = vh,
                manualZoomFactor = clamped,
            ) ?: return
            if (lp.width != targetW || lp.height != targetH) {
                lp.width = targetW
                lp.height = targetH
                if (lp is FrameLayout.LayoutParams) {
                    lp.gravity = Gravity.CENTER
                }
                videoSurface.layoutParams = lp
            }
        }
    }

    fun setAutoPipEnabled(enabled: Boolean) {
        runOnMain {
            playerPreferencesStore.setAutoPipEnabled(enabled)
            _state.update { it.copy(autoPipEnabled = enabled) }
        }
    }

    fun stopAndClose() {
        runOnMain {
            mediaGeneration += 1L
            openJob?.cancel()
            openJob = null
            remoteSubsJob?.cancel()
            remoteSubsJob = null
            playlistJob?.cancel()
            playlistJob = null
            mainHandler.removeCallbacksAndMessages(null)

            persistCurrentProgress(force = true)
            abandonAudioFocus()
            unregisterNoisyReceiver()

            attachedLayout?.removeOnLayoutChangeListener(layoutBoundsChangeListener)
            if (isLayoutAttachedToPlayer) {
                runCatching { mediaPlayer?.detachViews() }
                isLayoutAttachedToPlayer = false
            }
            attachedLayout = null
            isInPipMode = false
            needsVideoSurfaceRefreshOnReattach = false
            pendingPostReattachFrameRefresh = false
            sawVoutLossDuringPlayback = false
            lastKnownVideoTrackId = null

            // Release native LibVLC & MediaPlayer memory/threads off the Main thread (`VLC-05`)
            val oldPlayer = mediaPlayer
            val oldVlc = libVlc
            val oldPfd = activePfd
            oldPlayer?.setEventListener(null)
            mediaPlayer = null
            libVlc = null
            activePfd = null
            if (oldPlayer != null || oldVlc != null || oldPfd != null) {
                vlcTeardownExecutor.execute {
                    runCatching {
                        oldPlayer?.stop()
                        oldPlayer?.media = null
                        oldPlayer?.release()
                    }
                    runCatching { oldPfd?.close() }
                    runCatching { oldVlc?.release() }
                }
            }

            pendingRemoteMediaKey = null
            pendingOpen = null
            hasEnteredPlayingForCurrentMedia = false
            awaitingInitialSeekCompletion = false
            resumeAfterTransientFocusLoss = false
            currentUri = null
            currentFilePath = null
            currentMediaKey = ""
            currentTitle = ""
            currentRemoteItemId = null
            currentRemoteSubtitles = emptyList()
            currentIsFromExternal = false
            discoveredSiblingSubtitles = emptyList()
            externalSubtitleNames.clear()
            loadedRemoteSubtitleDisplayNames.clear()
            mainHandler.removeCallbacks(sleepTimerTickRunnable)
            sleepTimerDeadlineElapsedMs = null
            _sleepTimerRemainingMs.value = null
            lastChaptersLoadedForDurationMs = -1L
            _progress.value = PlaybackProgress()
            _zoomFactor.value = VideoZoomMath.MIN_MANUAL_ZOOM
            _state.value = PlayerUiState(
                autoPipEnabled = playerPreferencesStore.preferences.value.autoPipEnabled,
                manualZoomEnabled = playerPreferencesStore.preferences.value.manualZoomEnabled,
                autoPlayNextEpisode = playerPreferencesStore.preferences.value.autoPlayNextEpisode,
            )
            PlaybackService.stop(appContext)
        }
    }

    fun setAutoPlayNextEpisode(enabled: Boolean) {
        runOnMain {
            playerPreferencesStore.setAutoPlayNextEpisode(enabled)
            _state.update { it.copy(autoPlayNextEpisode = enabled) }
        }
    }

    fun setSleepTimer(option: SleepTimerOption) {
        runOnMain {
            mainHandler.removeCallbacks(sleepTimerTickRunnable)
            sleepTimerDeadlineElapsedMs = null
            when (option) {
                SleepTimerOption.OFF -> {
                    _sleepTimerRemainingMs.value = null
                    _state.update {
                        it.copy(
                            sleepTimerOption = SleepTimerOption.OFF,
                            sleepTimerCustomMinutes = null,
                            sleepTimerRemainingMs = null,
                            sleepTimerEndedPlayback = false,
                        )
                    }
                }
                SleepTimerOption.END_OF_VIDEO -> {
                    _sleepTimerRemainingMs.value = null
                    _state.update {
                        it.copy(
                            sleepTimerOption = SleepTimerOption.END_OF_VIDEO,
                            sleepTimerCustomMinutes = null,
                            sleepTimerRemainingMs = null,
                            sleepTimerEndedPlayback = false,
                        )
                    }
                }
                else -> {
                    val minutes = option.minutes ?: return@runOnMain
                    val totalMs = minutes * 60_000L
                    sleepTimerDeadlineElapsedMs = SystemClock.elapsedRealtime() + totalMs
                    _sleepTimerRemainingMs.value = totalMs
                    _state.update {
                        it.copy(
                            sleepTimerOption = option,
                            sleepTimerCustomMinutes = null,
                            sleepTimerRemainingMs = totalMs,
                            sleepTimerEndedPlayback = false,
                        )
                    }
                    mainHandler.postDelayed(sleepTimerTickRunnable, 1000L)
                }
            }
        }
    }

    fun setCustomSleepTimer(minutes: Int) {
        runOnMain {
            val clamped = minutes.coerceIn(5, 240)
            mainHandler.removeCallbacks(sleepTimerTickRunnable)
            val totalMs = clamped * 60_000L
            sleepTimerDeadlineElapsedMs = SystemClock.elapsedRealtime() + totalMs
            _sleepTimerRemainingMs.value = totalMs
            _state.update {
                it.copy(
                    sleepTimerOption = SleepTimerOption.CUSTOM,
                    sleepTimerCustomMinutes = clamped,
                    sleepTimerRemainingMs = totalMs,
                    sleepTimerEndedPlayback = false,
                )
            }
            mainHandler.postDelayed(sleepTimerTickRunnable, 1000L)
        }
    }

    fun seekToChapter(chapter: MediaChapter) {
        runOnMain {
            seekTo(chapter.startMs, fast = false)
            if (!_state.value.isPlaying) {
                play()
            }
        }
    }

    fun skipIntro() {
        runOnMain {
            val intro = _state.value.playbackMarkers.introWindow ?: return@runOnMain
            seekTo(intro.endMs, fast = false)
            if (!_state.value.isPlaying) {
                play()
            }
        }
    }

    fun showBanner(message: String, durationMs: Long = 2400L) {
        runOnMain {
            mainHandler.removeCallbacks(bannerClearRunnable)
            _state.update { it.copy(statusBanner = message) }
            mainHandler.postDelayed(bannerClearRunnable, durationMs)
        }
    }

    private fun scheduleResumeBannerClear() {
        mainHandler.removeCallbacks(resumeBannerClearRunnable)
        mainHandler.postDelayed(resumeBannerClearRunnable, 5000L)
    }

    private fun handleVlcEvent(event: MediaPlayer.Event) {
        when (event.type) {
            MediaPlayer.Event.Opening -> {
                _state.update { it.copy(isBuffering = true, errorMessage = null) }
            }
            MediaPlayer.Event.Buffering -> {
                val buffering = event.buffering < 100f
                if (_state.value.isBuffering != buffering) {
                    _state.update { it.copy(isBuffering = buffering) }
                }
            }
            MediaPlayer.Event.Playing -> {
                hasEnteredPlayingForCurrentMedia = true
                val player = mediaPlayer
                val length = player?.length?.takeIf { it > 0L } ?: _state.value.durationMs
                if (length > 0L && _progress.value.durationMs != length) {
                    _progress.value = _progress.value.copy(durationMs = length)
                }
                _state.update {
                    it.copy(
                        isPlaying = true,
                        isBuffering = false,
                        isEnded = false,
                        durationMs = length,
                    )
                }
                applyInitialRestoreIfReady(length)
                scheduleCoalescedTrackUpdate()
            }
            MediaPlayer.Event.Paused -> {
                _state.update { it.copy(isPlaying = false, isBuffering = false) }
                unregisterNoisyReceiver()
                if (hasEnteredPlayingForCurrentMedia && !awaitingInitialSeekCompletion) {
                    persistCurrentProgress(force = true)
                }
            }
            MediaPlayer.Event.Stopped -> {
                _state.update { it.copy(isPlaying = false, isBuffering = false) }
            }
            MediaPlayer.Event.EndReached -> {
                val duration = _progress.value.durationMs.takeIf { it > 0L } ?: _state.value.durationMs
                val lastKnownPos = _progress.value.positionMs.coerceAtLeast(0L)
                val isHttp = currentUri?.scheme?.let {
                    it.equals("http", ignoreCase = true) || it.equals("https", ignoreCase = true)
                } == true

                // Premature HTTP stream drop (< 95% watched): preserve resume position & offer Retry (`VLC-03`)
                if (isHttp && duration > 10_000L && !ResumePolicy.isCompleted(lastKnownPos, duration)) {
                    persistCurrentProgress(force = true)
                    abandonAudioFocus()
                    unregisterNoisyReceiver()
                    _state.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            isEnded = false,
                            isTempFastSpeed = false,
                            errorMessage = appContext.getString(R.string.err_playback_failed),
                        )
                    }
                    return
                }

                val endSleepTriggered = _state.value.sleepTimerOption == SleepTimerOption.END_OF_VIDEO
                if (endSleepTriggered) {
                    mainHandler.removeCallbacks(sleepTimerTickRunnable)
                    sleepTimerDeadlineElapsedMs = null
                    _sleepTimerRemainingMs.value = null
                }
                _progress.value = PlaybackProgress(positionMs = duration, durationMs = duration)
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        isEnded = true,
                        isTempFastSpeed = false,
                        positionMs = duration,
                        sleepTimerOption = if (endSleepTriggered) SleepTimerOption.OFF else it.sleepTimerOption,
                        sleepTimerCustomMinutes = if (endSleepTriggered) null else it.sleepTimerCustomMinutes,
                        sleepTimerRemainingMs = if (endSleepTriggered) null else it.sleepTimerRemainingMs,
                        sleepTimerEndedPlayback = endSleepTriggered,
                    )
                }
                persistCurrentProgress(force = true, overridePositionMs = duration)
                abandonAudioFocus()
                unregisterNoisyReceiver()
            }
            MediaPlayer.Event.EncounteredError -> {
                abandonAudioFocus()
                unregisterNoisyReceiver()
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = appContext.getString(R.string.err_playback_failed),
                    )
                }
            }
            MediaPlayer.Event.TimeChanged -> {
                // Ignore stale TimeChanged ticks before Playing or while initial resume seek is settling (`VLC-04`)
                if (!hasEnteredPlayingForCurrentMedia) return
                val elapsedSinceSeek = SystemClock.elapsedRealtime() - lastSeekElapsedMs
                val newTime = event.timeChanged.coerceAtLeast(0L)
                if (awaitingInitialSeekCompletion) {
                    val reachedTarget = newTime >= (pendingResumePositionMs - 5_000L).coerceAtLeast(0L)
                    if (!reachedTarget && elapsedSinceSeek < 1_500L) {
                        return
                    }
                    awaitingInitialSeekCompletion = false
                }
                if (elapsedSinceSeek >= 280L) {
                    val curState = _state.value
                    val playerLen = mediaPlayer?.length?.takeIf { it > 0L } ?: curState.durationMs
                    _progress.value = PlaybackProgress(positionMs = newTime, durationMs = playerLen)
                    if (curState.isBuffering || (playerLen > 0L && curState.durationMs != playerLen)) {
                        _state.update { current ->
                            current.copy(
                                durationMs = playerLen.takeIf { it > 0L } ?: current.durationMs,
                                isBuffering = false,
                            )
                        }
                    }
                    persistCurrentProgress(force = false)
                }
            }
            MediaPlayer.Event.LengthChanged -> {
                val length = event.lengthChanged.coerceAtLeast(0L)
                if (length > 0L) {
                    _progress.value = _progress.value.copy(durationMs = length)
                    _state.update { it.copy(durationMs = length) }
                    applyInitialRestoreIfReady(length)
                }
            }
            MediaPlayer.Event.ESAdded,
            MediaPlayer.Event.ESDeleted,
            MediaPlayer.Event.ESSelected -> {
                scheduleCoalescedTrackUpdate()
            }
            MediaPlayer.Event.Vout -> {
                if (hasAppliedInitialRestore && _state.value.hasMedia && !_state.value.isEnded) {
                    if (event.voutCount == 0) {
                        sawVoutLossDuringPlayback = true
                    } else if (event.voutCount > 0) {
                        if (pendingPostReattachFrameRefresh || sawVoutLossDuringPlayback) {
                            sawVoutLossDuringPlayback = false
                            schedulePostReattachFrameRefresh(80L)
                        }
                    }
                }
                scheduleCoalescedTrackUpdate()
            }
        }
    }

    private fun scheduleCoalescedTrackUpdate() {
        mainHandler.removeCallbacks(coalescedTrackUpdateRunnable)
        mainHandler.postDelayed(coalescedTrackUpdateRunnable, 60L)
    }

    private fun applyInitialRestoreIfReady(durationMs: Long) {
        if (hasAppliedInitialRestore) return
        val player = mediaPlayer ?: return
        hasAppliedInitialRestore = true

        if (pendingResumePositionMs > 0L) {
            val target = if (durationMs > 0L) {
                pendingResumePositionMs.coerceIn(0L, (durationMs - 2000L).coerceAtLeast(0L))
            } else {
                pendingResumePositionMs
            }
            if (target > 0L) {
                lastSeekElapsedMs = SystemClock.elapsedRealtime()
                runCatching { player.setTime(target, true) }.onFailure { player.time = target }
                _progress.value = PlaybackProgress(positionMs = target, durationMs = durationMs)
                _state.update { it.copy(positionMs = target) }
            }
        }

        if (pendingSavedSubtitleDelayMs != 0L) {
            player.spuDelay = pendingSavedSubtitleDelayMs * 1000L
        }

        // Delay track preference restoration slightly so LibVLC finishes enumerating MKV tracks
        mainHandler.removeCallbacks(restoreTracksRunnable)
        mainHandler.postDelayed(restoreTracksRunnable, 350L)
    }

    private fun restoreSavedTracksIfPresent() {
        val player = mediaPlayer ?: return
        val audioTracks = player.audioTracks?.filter { it.id != -1 }.orEmpty()
        val savedAudio = pendingSavedAudioTrackId
        if (savedAudio != null && audioTracks.any { it.id == savedAudio }) {
            player.audioTrack = savedAudio
            pendingSavedAudioTrackId = null
            hasAppliedPreferredAudio = true
            hasRestoredTracksForCurrentMedia = true
        } else if (savedAudio == null && !hasAppliedPreferredAudio && audioTracks.size > 1) {
            val pref = playerPreferencesStore.preferences.value.preferredAudioLanguage
            val candidates = audioTracks.map { desc ->
                AudioTrackCandidate(
                    id = desc.id,
                    name = desc.name.orEmpty(),
                    isDefault = desc.id == player.audioTrack,
                )
            }
            val chosen = AudioTrackSelector.selectPreferredTrackId(
                tracks = candidates,
                preference = pref,
                systemLanguage = AppLanguageManager.effectiveLanguageCode(appContext),
            )
            if (chosen != null && chosen != player.audioTrack) {
                runCatching { player.audioTrack = chosen }
            }
            hasAppliedPreferredAudio = true
            hasRestoredTracksForCurrentMedia = true
        } else if (audioTracks.isNotEmpty() && savedAudio == null) {
            hasRestoredTracksForCurrentMedia = true
        }

        val spuTracks = player.spuTracks?.toList().orEmpty()
        val savedSub = pendingSavedSubtitleTrackId
        if (savedSub != null && (savedSub == -1 || spuTracks.any { it.id == savedSub })) {
            player.spuTrack = savedSub
            pendingSavedSubtitleTrackId = null
            hasAutoSelectedSiblingSub = true
            hasRestoredTracksForCurrentMedia = true
        } else if (!hasAutoSelectedSiblingSub && (discoveredSiblingSubtitles.isNotEmpty() || loadedRemoteSubtitleDisplayNames.isNotEmpty())) {
            // Auto-select the first available subtitle track if sibling/remote subtitles were discovered
            // and nothing is currently selected.
            if (player.spuTrack == -1) {
                val candidate = spuTracks.firstOrNull { it.id != -1 }
                if (candidate != null) {
                    player.spuTrack = candidate.id
                }
            }
            hasAutoSelectedSiblingSub = true
        }
        refreshTracks()
    }

    private fun refreshTracks() {
        val player = mediaPlayer ?: return
        var activeAudio = player.audioTrack
        var activeSpu = player.spuTrack

        val rawAudioTracks = player.audioTracks?.filter { it.id != -1 }.orEmpty()
        // Late track restoration for slow LAN streams / large MKVs where ESAdded arrives after 350ms
        val lateSavedAudio = pendingSavedAudioTrackId
        if (lateSavedAudio != null && rawAudioTracks.any { it.id == lateSavedAudio }) {
            runCatching {
                player.audioTrack = lateSavedAudio
                activeAudio = lateSavedAudio
            }
            pendingSavedAudioTrackId = null
            hasAppliedPreferredAudio = true
            hasRestoredTracksForCurrentMedia = true
        } else if (!hasAppliedPreferredAudio && pendingSavedAudioTrackId == null && rawAudioTracks.size > 1) {
            val pref = playerPreferencesStore.preferences.value.preferredAudioLanguage
            val candidates = rawAudioTracks.map { desc ->
                AudioTrackCandidate(
                    id = desc.id,
                    name = desc.name.orEmpty(),
                    isDefault = desc.id == activeAudio,
                )
            }
            val chosen = AudioTrackSelector.selectPreferredTrackId(
                tracks = candidates,
                preference = pref,
                systemLanguage = AppLanguageManager.effectiveLanguageCode(appContext),
            )
            hasAppliedPreferredAudio = true
            hasRestoredTracksForCurrentMedia = true
            if (chosen != null && chosen != activeAudio) {
                runCatching {
                    player.audioTrack = chosen
                    activeAudio = chosen
                }
            }
        } else if (rawAudioTracks.isNotEmpty() && pendingSavedAudioTrackId == null) {
            hasRestoredTracksForCurrentMedia = true
        }

        val rawSpuTracks = player.spuTracks?.filter { it.id != -1 }.orEmpty()
        val lateSavedSub = pendingSavedSubtitleTrackId
        if (lateSavedSub != null && (lateSavedSub == -1 || rawSpuTracks.any { it.id == lateSavedSub })) {
            runCatching {
                player.spuTrack = lateSavedSub
                activeSpu = lateSavedSub
            }
            pendingSavedSubtitleTrackId = null
            hasAutoSelectedSiblingSub = true
            hasRestoredTracksForCurrentMedia = true
        }

        val audioList = rawAudioTracks
            .mapIndexed { idx, desc ->
                val cleanName = desc.name?.takeIf { it.isNotBlank() } ?: appContext.getString(R.string.track_audio_numbered, idx + 1)
                TrackOption(
                    id = desc.id,
                    name = cleanName,
                    isSelected = desc.id == activeAudio,
                )
            }

        val remoteSubCount = loadedRemoteSubtitleDisplayNames.size
        val subtitleList = buildList {
            add(
                TrackOption(
                    id = -1,
                    name = appContext.getString(R.string.track_disabled),
                    isSelected = activeSpu == -1,
                )
            )
            rawSpuTracks.forEachIndexed { idx, desc ->
                val rawName = desc.name?.takeIf { it.isNotBlank() } ?: appContext.getString(R.string.track_subtitle_numbered, idx + 1)
                val remoteTailOffset = rawSpuTracks.size - remoteSubCount
                val matchedRemoteName = if (remoteSubCount > 0 && idx >= remoteTailOffset && rawName.startsWith("Track ", ignoreCase = true)) {
                    loadedRemoteSubtitleDisplayNames.getOrNull(idx - remoteTailOffset)
                } else {
                    null
                }
                val isExt = matchedRemoteName != null || externalSubtitleNames.any { extName ->
                    rawName.contains(extName, ignoreCase = true) ||
                        (rawName.contains("Track", ignoreCase = true) && (discoveredSiblingSubtitles.isNotEmpty() || remoteSubCount > 0))
                }
                add(
                    TrackOption(
                        id = desc.id,
                        name = matchedRemoteName ?: rawName,
                        isSelected = desc.id == activeSpu,
                        isExternal = isExt,
                    )
                )
            }
        }

        _state.update {
            it.copy(
                audioTracks = audioList,
                subtitleTracks = subtitleList,
                activeAudioTrackId = activeAudio,
                activeSubtitleTrackId = activeSpu,
            )
        }
        refreshChapterMarkers(player)
    }

    private fun refreshChapterMarkers(player: MediaPlayer) {
        val durationMs = player.length.takeIf { it > 0L }
            ?: _progress.value.durationMs.takeIf { it > 0L }
            ?: _state.value.durationMs
        if (durationMs <= 0L || lastChaptersLoadedForDurationMs == durationMs) return
        val rawChapters = runCatching { player.getChapters(-1) }.getOrNull() ?: return
        lastChaptersLoadedForDurationMs = durationMs
        if (rawChapters.isEmpty()) {
            if (_state.value.chapters.isNotEmpty() || _state.value.playbackMarkers != DetectedPlaybackMarkers()) {
                _state.update { it.copy(chapters = emptyList(), playbackMarkers = DetectedPlaybackMarkers()) }
            }
            return
        }
        val chapters = rawChapters.mapIndexed { idx, ch ->
            val start = ch.timeOffset.coerceAtLeast(0L)
            val end = if (ch.duration > 0L) start + ch.duration else start
            MediaChapter(
                index = idx,
                name = ch.name?.trim().orEmpty().ifBlank { appContext.getString(R.string.chapter_numbered, idx + 1) },
                startMs = start,
                endMs = end,
            )
        }.sortedBy { it.startMs }
        val markers = ChapterMarkerDetector.detect(chapters, durationMs)
        if (_state.value.chapters != chapters || _state.value.playbackMarkers != markers) {
            _state.update { it.copy(chapters = chapters, playbackMarkers = markers) }
        }
    }

    private fun updateVideoDimensions() {
        val videoTrack = mediaPlayer?.currentVideoTrack ?: return
        if (videoTrack.width > 0 && videoTrack.height > 0) {
            val isRotated = when (videoTrack.orientation) {
                IMedia.VideoTrack.Orientation.LeftTop,
                IMedia.VideoTrack.Orientation.LeftBottom,
                IMedia.VideoTrack.Orientation.RightTop,
                IMedia.VideoTrack.Orientation.RightBottom -> true
                else -> false
            }
            val (displayWidth, displayHeight) = VideoZoomMath.computeDisplayDimensions(
                rawWidth = videoTrack.width,
                rawHeight = videoTrack.height,
                sarNum = videoTrack.sarNum,
                sarDen = videoTrack.sarDen,
                isRotated90Or270 = isRotated,
            ) ?: return
            var changed = false
            _state.update {
                if (it.hasKnownVideoDimensions && it.videoWidth == displayWidth && it.videoHeight == displayHeight) {
                    it
                } else {
                    changed = true
                    it.copy(
                        videoWidth = displayWidth,
                        videoHeight = displayHeight,
                        hasKnownVideoDimensions = true,
                    )
                }
            }
            if (changed && !isInPipMode) {
                val z = _zoomFactor.value
                if (z > 1.001f) {
                    applyManualZoomInternal(z)
                } else if (_state.value.scaleMode != VideoScaleMode.FIT) {
                    mediaPlayer?.updateVideoSurfaces()
                }
            }
        }
    }

    fun persistCurrentProgress(force: Boolean, overridePositionMs: Long? = null) {
        val key = currentMediaKey
        val uri = currentUri
        if (key.isBlank() || uri == null) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastPersistElapsedMs < PERIODIC_PERSIST_INTERVAL_MS) return
        lastPersistElapsedMs = now

        val snapshot = _state.value
        val prog = _progress.value
        val rawPosition = (overridePositionMs ?: prog.positionMs).coerceAtLeast(0L)
        val duration = prog.durationMs.takeIf { it > 0L } ?: snapshot.durationMs.coerceAtLeast(0L)
        // Preserve already-completed (>= 95%) green state if the user briefly re-opens a watched video
        // without crossing the start threshold (min(5%, 3 min)).
        val existing = historyStore.getRecord(key)
        val effectivePosition = if (
            overridePositionMs == null &&
            existing != null &&
            ResumePolicy.isCompleted(existing.positionMs, existing.durationMs) &&
            duration > 0L &&
            rawPosition < ResumePolicy.startThresholdMs(duration)
        ) {
            existing.positionMs
        } else {
            rawPosition
        }
        val savedAudioTrack = if (hasRestoredTracksForCurrentMedia) {
            snapshot.activeAudioTrackId.takeIf { it != -1 } ?: existing?.audioTrackId
        } else {
            existing?.audioTrackId
        }
        val savedSubTrack = if (hasRestoredTracksForCurrentMedia) {
            snapshot.activeSubtitleTrackId
        } else {
            existing?.subtitleTrackId
        }
        val record = PlaybackRecord(
            mediaKey = NetBounds.stripQueryAndFragmentIfHttp(key),
            uriString = NetBounds.stripQueryAndFragmentIfHttp(uri.toString()),
            filePath = currentFilePath,
            title = currentTitle,
            positionMs = effectivePosition,
            durationMs = duration.takeIf { it > 0L } ?: (existing?.durationMs ?: 0L),
            lastPlayedAt = System.currentTimeMillis(),
            audioTrackId = savedAudioTrack,
            subtitleTrackId = savedSubTrack,
            subtitleDelayMs = snapshot.subtitleDelayMs,
        )
        val remoteId = currentRemoteItemId
        // Never overwrite remote PC watched status with 0ms if user closed during initial buffering!
        val shouldSyncRemote = !remoteId.isNullOrBlank() && effectivePosition > 0L && record.durationMs > 0L
        persistScope.launch {
            if (effectivePosition > 0L || existing != null) {
                historyStore.saveRecord(record)
            }
            if (shouldSyncRemote) {
                remoteProgressMutex.withLock {
                    remoteServerClient.reportProgress(remoteId!!, record.positionMs, record.durationMs)
                }
            }
        }
    }

    private fun requestAudioFocus(): Int =
        runCatching { audioManager.requestAudioFocus(audioFocusRequest) }
            .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)

    private fun abandonAudioFocus() {
        runCatching { audioManager.abandonAudioFocusRequest(audioFocusRequest) }
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyReceiverRegistered = true
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        runCatching { appContext.unregisterReceiver(becomingNoisyReceiver) }
        noisyReceiverRegistered = false
    }

    private fun closeActivePfd() {
        runCatching { activePfd?.close() }
        activePfd = null
    }

    private inline fun runOnMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { block() }
        }
    }

    companion object {
        private const val PERIODIC_PERSIST_INTERVAL_MS = 15_000L
    }
}
