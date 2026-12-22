package fr.zakiev.player

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import fr.zakiev.player.data.DurationFilterStore
import fr.zakiev.player.data.FolderPlaylistResolver
import fr.zakiev.player.data.LocalVideoScanner
import fr.zakiev.player.data.PlaybackHistoryStore
import fr.zakiev.player.data.PlayerPreferencesStore
import fr.zakiev.player.data.RemoteImageCache
import fr.zakiev.player.data.RemoteServerClient
import fr.zakiev.player.data.TmdbMetadataRepository
import fr.zakiev.player.data.VideoThumbnailCache
import fr.zakiev.player.engine.ZakievPlayerController
import fr.zakiev.player.util.AppLanguageManager
import java.io.File

class ZakievApp : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguageManager.wrapContext(base))
    }

    lateinit var historyStore: PlaybackHistoryStore
        private set

    lateinit var durationFilterStore: DurationFilterStore
        private set

    lateinit var playerPreferencesStore: PlayerPreferencesStore
        private set

    lateinit var thumbnailCache: VideoThumbnailCache
        private set

    lateinit var remoteImageCache: RemoteImageCache
        private set

    lateinit var tmdbRepository: TmdbMetadataRepository
        private set

    lateinit var remoteServerClient: RemoteServerClient
        private set

    lateinit var videoScanner: LocalVideoScanner
        private set

    lateinit var playlistResolver: FolderPlaylistResolver
        private set

    lateinit var playerController: ZakievPlayerController
        private set

    override fun onCreate() {
        super.onCreate()
        historyStore = PlaybackHistoryStore(File(filesDir, "playback_history.dat"))
        durationFilterStore = DurationFilterStore(applicationContext)
        playerPreferencesStore = PlayerPreferencesStore(applicationContext)
        thumbnailCache = VideoThumbnailCache(applicationContext)
        remoteImageCache = RemoteImageCache(applicationContext)
        tmdbRepository = TmdbMetadataRepository(
            context = applicationContext,
            cacheFile = File(filesDir, "tmdb_metadata_cache.dat"),
        )
        remoteServerClient = RemoteServerClient(applicationContext)
        videoScanner = LocalVideoScanner(applicationContext)
        playlistResolver = FolderPlaylistResolver(videoScanner) { tmdbRepository.metadataMap.value }
        playerController = ZakievPlayerController(
            appContext = applicationContext,
            historyStore = historyStore,
            playlistResolver = playlistResolver,
            tmdbRepository = tmdbRepository,
            remoteServerClient = remoteServerClient,
            playerPreferencesStore = playerPreferencesStore,
        )
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!::thumbnailCache.isInitialized) return
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                // App UI is hidden (e.g. background audio): free up to 48 MiB of bitmap caches so LMK keeps PlaybackService alive
                thumbnailCache.trimMemory(evictAll = true)
                remoteImageCache.trimMemory(evictAll = true)
                tmdbRepository.trimTransientCaches()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                thumbnailCache.trimMemory(evictAll = false)
                remoteImageCache.trimMemory(evictAll = false)
                tmdbRepository.trimTransientCaches()
            }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (!::thumbnailCache.isInitialized) return
        thumbnailCache.trimMemory(evictAll = true)
        remoteImageCache.trimMemory(evictAll = true)
        tmdbRepository.trimTransientCaches()
    }
}
