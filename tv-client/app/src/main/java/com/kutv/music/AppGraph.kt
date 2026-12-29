package com.kutv.music

import android.content.Context
import androidx.media3.session.MediaController
import com.kutv.music.application.auth.AuthUseCases
import com.kutv.music.application.playback.CompositeLyricsRepository
import com.kutv.music.application.playback.Media3PlayerPort
import com.kutv.music.application.playback.MusicRepositoryLyricsRepository
import com.kutv.music.application.playback.PlaybackControllerFacade
import com.kutv.music.application.playback.PlaybackErrorRuntime
import com.kutv.music.application.playback.PlaybackQueueRuntimeCommands
import com.kutv.music.application.settings.TvSettingsRepository
import kotlinx.coroutines.CoroutineScope
import com.kutv.music.application.auth.AndroidQrImageRenderer
import com.kutv.music.application.content.SharePresentationUseCase
import com.kutv.music.data.KugouDirectMusicRepository
import com.kutv.music.data.KugouTvContentRepository
import com.kutv.music.data.MusicRepository
import com.kutv.music.data.content.KugouBrowseDomain
import com.kutv.music.data.content.KugouDetailDomain
import com.kutv.music.data.content.KugouLibraryDomain
import com.kutv.music.direct.EncryptedKugouCredentialStore
import com.kutv.music.direct.KugouCredentialStore
import com.kutv.music.direct.KugouCrypto
import com.kutv.music.direct.KugouDeviceRegistrar
import com.kutv.music.direct.KugouDeviceStore
import com.kutv.music.direct.KugouDirectApi
import com.kutv.music.direct.KugouDirectAuth
import com.kutv.music.direct.KugouHttpClient
import com.kutv.music.direct.KugouSessionManager
import com.kutv.music.direct.OkHttpKugouTransport
import com.kutv.music.direct.SharedPreferencesDirectKeyValueStore
import com.kutv.music.direct.content.KugouBrowseApi
import com.kutv.music.direct.content.KugouCommentApi
import com.kutv.music.direct.content.KugouDetailApi
import com.kutv.music.direct.content.KugouLibraryApi
import com.kutv.music.player.KugouDirectPlaybackResolver
import com.kutv.music.player.EncryptedPlaybackResumeStore
import com.kutv.music.player.PlaybackResumeStore
import com.kutv.music.player.QueueTrackResolver
import com.kutv.music.video.PlaybackOwnership
import com.kutv.music.video.MvResolverAdmission
import com.kutv.music.webdav.EncryptedWebDavAccountStore
import com.kutv.music.webdav.SmbArtworkFetcher
import com.kutv.music.webdav.SmbClient
import com.kutv.music.webdav.WebDavAccountStore
import com.kutv.music.webdav.WebDavClient
import com.kutv.music.webdav.WebDavOriginAuthInterceptor
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import androidx.security.crypto.MasterKey
import java.io.File
import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher

object AppGraph {
    @Volatile
    private var initialized = false

    lateinit var credentialStore: KugouCredentialStore
        private set

    lateinit var deviceStore: KugouDeviceStore
        private set

    lateinit var directApi: KugouDirectApi
        private set

    lateinit var httpClient: KugouHttpClient
        private set

    lateinit var sessionManager: KugouSessionManager
        private set

    lateinit var musicRepository: MusicRepository
        private set

    lateinit var tvContentRepository: KugouTvContentRepository
        private set

    lateinit var playbackResolver: QueueTrackResolver
        private set

    lateinit var playbackResumeStore: PlaybackResumeStore
        private set

    val playbackOwnership = PlaybackOwnership()
    val mvResolverAdmission = MvResolverAdmission()

    lateinit var authUseCases: AuthUseCases
        private set

    lateinit var settingsRepository: TvSettingsRepository
        private set

    lateinit var webDavAccountStore: WebDavAccountStore
        private set

    lateinit var smbClient: SmbClient
        private set

    lateinit var webDavClient: WebDavClient
        private set

    lateinit var mediaOkHttpClient: okhttp3.OkHttpClient
        private set

    val baseOkHttpClient: okhttp3.OkHttpClient by lazy {
        okhttp3.OkHttpClient.Builder()
            .dispatcher(
                Dispatcher().apply {
                    maxRequests = 64
                    maxRequestsPerHost = 12
                },
            )
            .connectionPool(ConnectionPool(12, 5, TimeUnit.MINUTES))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun createPlaybackFacade(controller: MediaController, scope: CoroutineScope) = PlaybackControllerFacade(
        player = Media3PlayerPort(controller),
        queueCommands = PlaybackQueueRuntimeCommands(directApi::track),
        lyricsRepository = CompositeLyricsRepository(
            fallback = MusicRepositoryLyricsRepository(musicRepository),
            trackLookup = { id ->
                val queueItem = com.kutv.music.player.PlaybackQueueRuntime.currentSnapshot().queue
                    .firstOrNull { it.id == id }
                if (queueItem != null) {
                    com.kutv.music.core.model.Track(
                        id = queueItem.id,
                        title = queueItem.title,
                        artists = queueItem.artists,
                        album = queueItem.album,
                        artworkUri = queueItem.artworkUrl,
                        durationMs = queueItem.durationMs,
                        qualities = queueItem.qualities,
                        source = queueItem.source,
                    )
                } else {
                    directApi.track(id)
                }
            },
            webDavAccountStore = webDavAccountStore,
            webDavClient = webDavClient,
            metadataLyricsSearch = directApi::searchLyricsByMetadata,
        ),
        scope = scope,
        errorStore = PlaybackErrorRuntime.store,
        queueHash = { id ->
            val queue = com.kutv.music.player.PlaybackQueueRuntime.currentSnapshot()
            val source = queue.queue.getOrNull(queue.currentIndex)?.takeIf { it.id == id }?.source ?: directApi.track(id)?.source
            (source as? com.kutv.music.core.model.PlaybackSource.Kugou)?.hash
        },
        onLyricsFailure = { reason ->
            android.util.Log.w("KU·TV", "lyrics_load_failed:$reason")
        },
    )

    fun initialize(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appContext = context.applicationContext
            val sharedMasterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            credentialStore = EncryptedKugouCredentialStore(appContext, sharedMasterKey)
            deviceStore = KugouDeviceStore(SharedPreferencesDirectKeyValueStore(appContext))
            val client = KugouHttpClient(
                deviceProvider = deviceStore::getOrCreate,
                credentialProvider = credentialStore::loadCredentials,
                transport = OkHttpKugouTransport(baseOkHttpClient),
            )
            httpClient = client
            val registrar = KugouDeviceRegistrar(deviceStore, client)
            val auth = KugouDirectAuth(client, deviceStore::getOrCreate)
            sessionManager = KugouSessionManager(auth, credentialStore)
            authUseCases = AuthUseCases(sessionManager, AndroidQrImageRenderer::render)
            directApi = KugouDirectApi(
                executor = client,
                credentialProvider = credentialStore::loadCredentials,
                deviceProvider = deviceStore::getOrCreate,
                ensureDeviceRegistered = { registrar.ensureRegistered() },
                sessionManager = sessionManager,
                protectedTrackIds = {
                    com.kutv.music.player.PlaybackQueueRuntime.currentSnapshot().queue
                        .mapTo(HashSet()) { it.id }
                },
                fallbackTrackLookup = { id ->
                    com.kutv.music.player.PlaybackQueueRuntime.currentSnapshot().queue
                        .firstOrNull { it.id == id }
                        ?.let { item ->
                            com.kutv.music.core.model.Track(
                                id = item.id,
                                title = item.title,
                                artists = item.artists,
                                album = item.album,
                                artworkUri = item.artworkUrl,
                                durationMs = item.durationMs,
                                qualities = item.qualities,
                                source = item.source,
                            )
                        }
                },
            )
            musicRepository = KugouDirectMusicRepository(
                gateway = directApi,
            )
            val midProvider = { KugouCrypto.deriveMid(deviceStore.getOrCreate().mid) }
            val browseDomain = KugouBrowseDomain(
                api = KugouBrowseApi(client, midProvider),
                rememberTracks = directApi::rememberTracks,
                trackLookup = directApi::track,
            )
            val detailDomain = KugouDetailDomain(
                api = KugouDetailApi(
                    executor = client,
                    credentialsProvider = credentialStore::loadCredentials,
                    midProvider = midProvider,
                ),
                commentApi = KugouCommentApi(client),
                rememberTracks = directApi::rememberTracks,
                trackLookup = directApi::track,
            )
            val libraryDomain = KugouLibraryDomain(
                api = KugouLibraryApi(
                    executor = client,
                    rawExecutor = client,
                    sessionManager = sessionManager,
                    credentialsProvider = credentialStore::loadCredentials,
                    deviceProvider = deviceStore::getOrCreate,
                ),
                rememberTracks = directApi::rememberTracks,
                trackLookup = directApi::track,
                sharePresentation = SharePresentationUseCase(AndroidQrImageRenderer),
            )
            tvContentRepository = KugouTvContentRepository(
                browseDomain = browseDomain,
                detailDomain = detailDomain,
                libraryDomain = libraryDomain,
            )
            settingsRepository = TvSettingsRepository(SharedPreferencesDirectKeyValueStore(appContext))
            webDavAccountStore = EncryptedWebDavAccountStore(appContext, sharedMasterKey)
            smbClient = SmbClient()
            mediaOkHttpClient = baseOkHttpClient.newBuilder()
                .addNetworkInterceptor(WebDavOriginAuthInterceptor(webDavAccountStore::list))
                .build()
            webDavClient = WebDavClient(mediaOkHttpClient, smbClient)
            Coil.setImageLoader(
                ImageLoader.Builder(appContext)
                    .okHttpClient(mediaOkHttpClient)
                    .memoryCache {
                        MemoryCache.Builder(appContext)
                            .maxSizePercent(0.20)
                            .build()
                    }
                    .diskCache {
                        DiskCache.Builder()
                            .directory(File(appContext.cacheDir, "coil_image_cache"))
                            .maxSizeBytes(64L * 1024L * 1024L)
                            .build()
                    }
                    .respectCacheHeaders(false)
                    .allowRgb565(true)
                    .components {
                        add(SmbArtworkFetcher.Factory(webDavAccountStore, smbClient))
                    }
                    .build(),
            )
            playbackResolver = KugouDirectPlaybackResolver(
                api = directApi,
                preferredQuality = { settingsRepository.get().defaultQuality },
                webDavAccountStore = webDavAccountStore,
            )
            playbackResumeStore = EncryptedPlaybackResumeStore(appContext, sharedMasterKey)
            initialized = true
        }
    }
}
