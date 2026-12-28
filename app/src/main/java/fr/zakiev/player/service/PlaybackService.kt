package fr.zakiev.player.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import fr.zakiev.player.R
import fr.zakiev.player.ZakievApp
import fr.zakiev.player.model.PlayerUiState
import fr.zakiev.player.player.PlayerActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class PlaybackService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var notificationManager: NotificationManager
    private var wakeLock: PowerManager.WakeLock? = null

    private var lastArtworkKey: String? = null
    private var currentArtwork: Bitmap? = null
    private var lastNotifiedPlaying: Boolean? = null
    private var lastNotifiedTitle: String? = null
    private var lastNotifiedDuration: Long = -1L
    private var lastMetaKey: String? = null
    private var lastMetaTitle: String? = null
    private var lastMetaDuration: Long = -1L
    private var lastMetaArtwork: Bitmap? = null
    private var lastSessionPlaybackState: Int = -1
    private var lastSessionSpeed: Float = -1f
    private var lastSessionMediaKey: String? = null
    private var lastSessionPosSyncMs: Long = -1L
    private var lastSessionSyncElapsedMs: Long = 0L
    private var isForegroundStarted: Boolean = false
    private var hasPostedNotification: Boolean = false
    private var stopReceiverRegistered: Boolean = false

    private val stopNotificationReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_STOP_BROADCAST) {
                app.playerController.stopAndClose()
                stopSelf()
            }
        }
    }

    private val app: ZakievApp
        get() = application as ZakievApp

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel()
        initMediaSession()
        initWakeLock()
        registerStopReceiver()
        observePlayerState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent != null) {
            MediaButtonReceiver.handleIntent(mediaSession, intent)
            when (intent.action) {
                ACTION_PLAY_PAUSE -> app.playerController.togglePlayPause()
                ACTION_REWIND_10 -> app.playerController.seekBy(-10_000L, fast = true)
                ACTION_FORWARD_10 -> app.playerController.seekBy(10_000L, fast = true)
                ACTION_STOP -> {
                    // Android 8–16 contract: if invoked via startForegroundService while detached,
                    // satisfy startForeground() before stopping to prevent ForegroundServiceDidNotStartInTimeException (`SVC-01`)
                    if (!isForegroundStarted) {
                        startForegroundCompat(buildNotification(app.playerController.state.value))
                    }
                    if (isForegroundStarted) {
                        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                        isForegroundStarted = false
                    }
                    app.playerController.stopAndClose()
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
        }

        val state = app.playerController.state.value
        if (state.hasMedia) {
            updateMediaSession(state)
            postForegroundNotification(state, fromStartCommand = true)
        } else {
            // Safeguard for Android 8+ startForegroundService contract
            if (!isForegroundStarted) {
                val placeholder = buildNotification(state)
                startForegroundCompat(placeholder)
            }
            if (isForegroundStarted) {
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                isForegroundStarted = false
            }
            hasPostedNotification = false
            stopSelf()
            return START_NOT_STICKY
        }

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // If user swipes away app from recents while paused, clean up cleanly; if playing, keep background audio!
        if (!app.playerController.state.value.isPlaying) {
            app.playerController.stopAndClose()
            stopSelf()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterStopReceiver()
        currentArtwork = null
        lastArtworkKey = null
        lastMetaArtwork = null
        releaseWakeLock()
        serviceScope.cancel()
        mediaSession.isActive = false
        mediaSession.release()
    }

    private fun registerStopReceiver() {
        if (stopReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                this,
                stopNotificationReceiver,
                IntentFilter(ACTION_STOP_BROADCAST),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            stopReceiverRegistered = true
        }
    }

    private fun unregisterStopReceiver() {
        if (!stopReceiverRegistered) return
        runCatching { unregisterReceiver(stopNotificationReceiver) }
        stopReceiverRegistered = false
    }

    private fun initMediaSession() {
        mediaSession = MediaSessionCompat(this, "ZakievMediaSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    app.playerController.play()
                }

                override fun onPause() {
                    app.playerController.pause()
                }

                override fun onSeekTo(pos: Long) {
                    app.playerController.seekTo(pos, fast = false)
                }

                override fun onRewind() {
                    app.playerController.seekBy(-10_000L, fast = true)
                }

                override fun onFastForward() {
                    app.playerController.seekBy(10_000L, fast = true)
                }

                override fun onSkipToNext() {
                    app.playerController.playNextInPlaylist()
                }

                override fun onSkipToPrevious() {
                    app.playerController.playPreviousInPlaylist()
                }

                override fun onStop() {
                    app.playerController.stopAndClose()
                    stopSelf()
                }
            })
            isActive = true
        }
    }

    private fun initWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Zakiev::BackgroundAudio").apply {
            setReferenceCounted(false)
        }
    }

    private fun updateWakeLock(isPlaying: Boolean) {
        val lock = wakeLock ?: return
        if (isPlaying) {
            if (!lock.isHeld) {
                lock.acquire(6 * 60 * 60 * 1000L) // 6h safety cap
            }
        } else {
            if (lock.isHeld) {
                lock.release()
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
    }

    private fun observePlayerState() {
        serviceScope.launch {
            app.playerController.state.collectLatest { state ->
                if (!state.hasMedia) {
                    updateWakeLock(false)
                    currentArtwork = null
                    lastArtworkKey = null
                    lastMetaKey = null
                    lastMetaArtwork = null
                    if (isForegroundStarted) {
                        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                        isForegroundStarted = false
                    }
                    if (hasPostedNotification) {
                        runCatching { notificationManager.cancel(NOTIFICATION_ID) }
                        hasPostedNotification = false
                    }
                    // Release idle Service + MediaSession when playback ends/fails with no active media (`SVC-03`)
                    stopSelf()
                    return@collectLatest
                }

                updateWakeLock(state.isPlaying)
                loadArtworkIfNeeded(state)
                updateMediaSession(state)

                val shouldUpdateNotif = !hasPostedNotification ||
                    lastNotifiedPlaying != (state.isPlaying || state.isBuffering) ||
                    lastNotifiedTitle != state.title ||
                    lastNotifiedDuration != state.durationMs

                if (shouldUpdateNotif) {
                    lastNotifiedPlaying = (state.isPlaying || state.isBuffering)
                    lastNotifiedTitle = state.title
                    lastNotifiedDuration = state.durationMs
                    postForegroundNotification(state, fromStartCommand = false)
                }
            }
        }
    }

    private fun loadArtworkIfNeeded(state: PlayerUiState) {
        if (state.mediaKey.isBlank() || state.mediaKey == lastArtworkKey) return
        lastArtworkKey = state.mediaKey
        currentArtwork = app.thumbnailCache.getCached(state.mediaKey)
        if (currentArtwork != null) return

        val uri = runCatching { Uri.parse(state.uriString) }.getOrNull() ?: return
        val isHttp = uri.scheme.equals("http", ignoreCase = true) ||
            uri.scheme.equals("https", ignoreCase = true)
        if (isHttp) {
            // Never pass remote stream URLs (which may contain ephemeral tokens) to MediaMetadataRetriever;
            // use the validated TMDB poster/still instead if available.
            val tmdbImg = app.tmdbRepository.getCached(state.mediaKey)?.preferredLandscapeImageUrl
            if (!tmdbImg.isNullOrBlank()) {
                serviceScope.launch {
                    val bmp = app.remoteImageCache.load(tmdbImg)
                    if (bmp != null && lastArtworkKey == state.mediaKey) {
                        currentArtwork = bmp
                        val latest = app.playerController.state.value
                        if (latest.hasMedia) {
                            updateMediaSession(latest)
                            postForegroundNotification(latest, fromStartCommand = false)
                        }
                    }
                }
            }
            return
        }
        serviceScope.launch {
            val bmp = app.thumbnailCache.load(
                key = state.mediaKey,
                uri = uri,
                filePath = state.filePath,
                durationMs = state.durationMs,
            )
            if (bmp != null && lastArtworkKey == state.mediaKey) {
                currentArtwork = bmp
                val latest = app.playerController.state.value
                if (latest.hasMedia) {
                    updateMediaSession(latest)
                    postForegroundNotification(latest, fromStartCommand = false)
                }
            }
        }
    }

    private fun updateMediaSession(state: PlayerUiState) {
        val playbackState = when {
            state.isBuffering -> PlaybackStateCompat.STATE_BUFFERING
            state.isPlaying -> PlaybackStateCompat.STATE_PLAYING
            state.isEnded -> PlaybackStateCompat.STATE_STOPPED
            else -> PlaybackStateCompat.STATE_PAUSED
        }
        val speed = if (state.isPlaying) state.effectiveSpeed else 0f
        val posMs = app.playerController.progress.value.positionMs
        val nowElapsed = SystemClock.elapsedRealtime()

        // Android interpolates playback position from (position, speed, updateTime),
        // so only push PlaybackState on state/speed/media/seek changes or periodic 15s resync.
        val posJumped = lastSessionPosSyncMs < 0L || kotlin.math.abs(posMs - lastSessionPosSyncMs) > 2500L
        val shouldPushPlaybackState = playbackState != lastSessionPlaybackState ||
            speed != lastSessionSpeed ||
            state.mediaKey != lastSessionMediaKey ||
            posJumped ||
            (nowElapsed - lastSessionSyncElapsedMs >= 15_000L)

        if (shouldPushPlaybackState) {
            lastSessionPlaybackState = playbackState
            lastSessionSpeed = speed
            lastSessionMediaKey = state.mediaKey
            lastSessionPosSyncMs = posMs
            lastSessionSyncElapsedMs = nowElapsed

            val actions = PlaybackStateCompat.ACTION_PLAY or
                PlaybackStateCompat.ACTION_PAUSE or
                PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_SEEK_TO or
                PlaybackStateCompat.ACTION_REWIND or
                PlaybackStateCompat.ACTION_FAST_FORWARD or
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                PlaybackStateCompat.ACTION_STOP

            mediaSession.setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(actions)
                    .setState(playbackState, posMs, speed)
                    .build()
            )
        }

        val displayTitle = app.tmdbRepository.getCached(state.mediaKey)?.playerDisplayTitle
            ?: state.title.ifBlank { getString(R.string.app_name) }
        val safeDuration = state.durationMs.coerceAtLeast(0L)

        // Only serialize & send MediaMetadataCompat (with Bitmap artwork) over Binder when metadata actually changes!
        val metadataChanged = state.mediaKey != lastMetaKey ||
            displayTitle != lastMetaTitle ||
            safeDuration != lastMetaDuration ||
            currentArtwork !== lastMetaArtwork

        if (metadataChanged) {
            lastMetaKey = state.mediaKey
            lastMetaTitle = displayTitle
            lastMetaDuration = safeDuration
            lastMetaArtwork = currentArtwork

            val metadataBuilder = MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, displayTitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, getString(R.string.app_name))
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, safeDuration)
            currentArtwork?.let {
                metadataBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it)
            }
            mediaSession.setMetadata(metadataBuilder.build())
        }
    }

    private fun postForegroundNotification(state: PlayerUiState, fromStartCommand: Boolean) {
        val notification = buildNotification(state)
        // Keep FGS active during transient audio focus loss (e.g. phone call) and playlist item switches (`SVC-02`)
        val keepForeground = state.isPlaying ||
            state.isBuffering ||
            app.playerController.isAwaitingTransientFocusResume ||
            app.playerController.isOpeningNextMedia
        if (keepForeground) {
            if (!isForegroundStarted) {
                val started = startForegroundCompat(notification)
                if (!started) {
                    // Android 12–16 denied background FGS promotion: pause playback cleanly instead of running without FGS (`SVC-02`)
                    if (state.isPlaying) {
                        app.playerController.pauseFromFgsDenied()
                    }
                    val pausedNotif = buildNotification(state.copy(isPlaying = false, isBuffering = false))
                    runCatching { notificationManager.notify(NOTIFICATION_ID, pausedNotif) }
                    hasPostedNotification = true
                    return
                }
            } else {
                runCatching { notificationManager.notify(NOTIFICATION_ID, notification) }
            }
            hasPostedNotification = true
        } else {
            // Only enter foreground briefly when strictly required by startForegroundService() in onStartCommand
            if (fromStartCommand && !isForegroundStarted) {
                startForegroundCompat(notification)
            }
            if (isForegroundStarted) {
                runCatching { stopForeground(STOP_FOREGROUND_DETACH) }
                isForegroundStarted = false
            }
            runCatching { notificationManager.notify(NOTIFICATION_ID, notification) }
            hasPostedNotification = true
        }
    }

    private fun startForegroundCompat(notification: Notification): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForegroundStarted = true
            true
        }.getOrDefault(false)
    }

    private fun buildNotification(state: PlayerUiState): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, PlayerActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val rewindAction = NotificationCompat.Action(
            R.drawable.ic_replay_10,
            getString(R.string.action_rewind_10),
            servicePendingIntent(ACTION_REWIND_10, 1),
        )
        val playPauseAction = NotificationCompat.Action(
            if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
            if (state.isPlaying) getString(R.string.action_pause) else getString(R.string.action_play),
            servicePendingIntent(ACTION_PLAY_PAUSE, 2),
        )
        val forwardAction = NotificationCompat.Action(
            R.drawable.ic_forward_10,
            getString(R.string.action_forward_10),
            servicePendingIntent(ACTION_FORWARD_10, 3),
        )
        val stopAction = NotificationCompat.Action(
            R.drawable.ic_close,
            getString(R.string.action_stop),
            stopBroadcastPendingIntent(4),
        )

        val displayTitle = app.tmdbRepository.getCached(state.mediaKey)?.playerDisplayTitle
            ?: state.title.ifBlank { getString(R.string.app_name) }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_zakiev)
            .setContentTitle(displayTitle)
            .setContentText(
                if (state.isPlaying) getString(R.string.playback_playing)
                else getString(R.string.playback_paused)
            )
            .setLargeIcon(currentArtwork)
            .setContentIntent(contentIntent)
            .setDeleteIntent(stopBroadcastPendingIntent(5))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(state.isPlaying || state.isBuffering)
            .setShowWhen(false)
            .addAction(rewindAction)
            .addAction(playPauseAction)
            .addAction(forwardAction)
            .addAction(stopAction)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun stopBroadcastPendingIntent(requestCode: Int): PendingIntent {
        // Non-exported internal broadcast avoids startForegroundService() contract on Stop / notification swipe (`SVC-01`)
        val intent = Intent(ACTION_STOP_BROADCAST).setPackage(packageName)
        return PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).setAction(action)
        return PendingIntent.getForegroundService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "zakiev_playback_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_PLAY_PAUSE = "fr.zakiev.player.action.PLAY_PAUSE"
        const val ACTION_REWIND_10 = "fr.zakiev.player.action.REWIND_10"
        const val ACTION_FORWARD_10 = "fr.zakiev.player.action.FORWARD_10"
        const val ACTION_STOP = "fr.zakiev.player.action.STOP"
        private const val ACTION_STOP_BROADCAST = "fr.zakiev.player.action.STOP_BROADCAST"

        fun startOrUpdate(context: Context) {
            val intent = Intent(context, PlaybackService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, PlaybackService::class.java))
            }
        }
    }
}
