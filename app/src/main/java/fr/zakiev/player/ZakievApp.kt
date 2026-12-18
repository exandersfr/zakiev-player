package fr.zakiev.player

import android.app.Application
import fr.zakiev.player.data.FolderPlaylistResolver
import fr.zakiev.player.data.GitHubUpdateChecker
import fr.zakiev.player.data.LocalVideoScanner
import fr.zakiev.player.data.PlaybackHistoryStore
import fr.zakiev.player.data.RemoteImageCache
import fr.zakiev.player.data.RemoteServerClient
import fr.zakiev.player.data.TmdbMetadataRepository
import fr.zakiev.player.data.VideoThumbnailCache
import fr.zakiev.player.engine.ZakievPlayerController
import java.io.File

class ZakievApp : Application() {

    lateinit var historyStore: PlaybackHistoryStore
        private set

    lateinit var thumbnailCache: VideoThumbnailCache
        private set

    lateinit var remoteImageCache: RemoteImageCache
        private set

    lateinit var tmdbRepository: TmdbMetadataRepository
        private set

    lateinit var remoteServerClient: RemoteServerClient
        private set

    lateinit var updateChecker: GitHubUpdateChecker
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
        thumbnailCache = VideoThumbnailCache(applicationContext)
        remoteImageCache = RemoteImageCache(applicationContext)
        tmdbRepository = TmdbMetadataRepository(
            context = applicationContext,
            cacheFile = File(filesDir, "tmdb_metadata_cache.dat"),
        )
        remoteServerClient = RemoteServerClient(applicationContext)
        updateChecker = GitHubUpdateChecker(applicationContext)
        videoScanner = LocalVideoScanner(applicationContext)
        playlistResolver = FolderPlaylistResolver(videoScanner)
        playerController = ZakievPlayerController(
            appContext = applicationContext,
            historyStore = historyStore,
            playlistResolver = playlistResolver,
            tmdbRepository = tmdbRepository,
            remoteServerClient = remoteServerClient,
        )
    }
}
