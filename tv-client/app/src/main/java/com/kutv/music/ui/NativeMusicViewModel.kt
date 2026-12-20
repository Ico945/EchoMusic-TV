package com.kutv.music.ui

import android.app.Application
import android.content.ComponentName
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.kutv.music.AppGraph
import com.kutv.music.BuildConfig
import com.kutv.music.application.playback.PlaybackControllerFacade
import com.kutv.music.application.playback.toQueueTrack
import com.kutv.music.core.model.*
import kotlinx.coroutines.sync.withLock
import com.kutv.music.player.MusicService
import com.kutv.music.player.PlaybackQueueRuntime
import com.kutv.music.update.AppUpdateController
import com.kutv.music.update.GithubUpdateClient
import com.kutv.music.update.UpdateUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class BrowseFeeds(
    val home: HomeContent? = null,
    val gallery: ExploreContent? = null,
    val stations: List<RadioStation> = emptyList(),
    val playlistCategories: List<PlaylistCategory> = emptyList(),
    val homeReady: Boolean = false,
    val galleryReady: Boolean = false,
    val radioReady: Boolean = false,
) {
    val dailyTracks = home?.shelves?.find { it.id == "daily" }?.tracks.orEmpty().distinctBy(Track::id)

    private val playlists = gallery?.newPlaylists.orEmpty().distinctBy { (it.detailId ?: it.id).removePrefix("playlist:") }
    val heroPlaylist = playlists.firstOrNull()?.takeIf { dailyTracks.isNotEmpty() }
    val shelfPlaylists = if (heroPlaylist == null) playlists else playlists.drop(1)
}

internal data class TrackPageContinuation(
    val nextCursor: String?,
    val loadPage: suspend (String) -> Result<PagedResult<Track>>,
)

enum class DataConnection { STARTING, READY, FAILED }

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class NativeMusicViewModel(application: Application) : AndroidViewModel(application) {
    val music get() = AppGraph.musicRepository
    val content get() = AppGraph.tvContentRepository
    val auth get() = AppGraph.authUseCases
    val session get() = AppGraph.sessionManager.state
    val settings get() = AppGraph.settingsRepository
    val webDavStore get() = AppGraph.webDavAccountStore
    val webDavClient get() = AppGraph.webDavClient

    private val connected = MutableStateFlow<PlaybackControllerFacade?>(null)
    val playback = connected.asStateFlow()
    private var connecting: ListenableFuture<MediaController>? = null
    private var ready = CompletableDeferred<PlaybackControllerFacade?>()
    private val feedback = MutableStateFlow<String?>(null)
    val message = feedback.asStateFlow()

    private val data = MutableStateFlow(DataConnection.STARTING)
    val dataConnection = data.asStateFlow()

    private var started = false
    private var startupUpdateChecked = false
    private var authRestoreReady = CompletableDeferred<Unit>()

    private val updateController by lazy {
        AppUpdateController(
            appContext = getApplication<Application>().applicationContext,
            client = GithubUpdateClient(client = AppGraph.baseOkHttpClient),
            currentVersionName = BuildConfig.VERSION_NAME,
            scope = viewModelScope,
        )
    }
    val updateState: kotlinx.coroutines.flow.StateFlow<UpdateUiState> get() = updateController.state

    fun checkForUpdates(silent: Boolean = false) = updateController.checkForUpdates(silent, ::notifyUser)
    fun downloadAndInstallUpdate() = updateController.downloadAndInstall(::notifyUser)
    fun cancelUpdateDownload() = updateController.cancelDownload()
    fun installDownloadedUpdate() = updateController.installDownloaded(::notifyUser)
    fun openInstallPermissionSettings() = updateController.openInstallPermissionSettings(::notifyUser)
    fun refreshUpdatePermission() = updateController.refreshPermissionState()

    fun start() {
        if (started) return
        started = true
        initializeData()
    }

    fun retryData() {
        if (data.value == DataConnection.FAILED) initializeData()
    }

    private fun initializeData() {
        data.value = DataConnection.STARTING
        authRestoreReady = CompletableDeferred()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { AppGraph.initialize(getApplication()) }
            } catch (e: CancellationException) {
                authRestoreReady.complete(Unit)
                throw e
            } catch (_: Exception) {
                authRestoreReady.complete(Unit)
                data.value = DataConnection.FAILED
                return@launch
            }
            data.value = DataConnection.READY
            if (!startupUpdateChecked) {
                startupUpdateChecked = true
                viewModelScope.launch {
                    kotlinx.coroutines.delay(3_000L)
                    checkForUpdates(silent = true)
                }
            }
            connect()
            try {
                auth.restore()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                feedback.value = "账号状态暂时无法更新"
            } finally {
                authRestoreReady.complete(Unit)
            }
        }
    }

    private fun connect() {
        if (connecting != null || connected.value != null) return
        val context = getApplication<Application>()
        val token = SessionToken(context, ComponentName(context, MusicService::class.java))
        val completion = CompletableDeferred<PlaybackControllerFacade?>()
        ready = completion
        val future = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (ready === completion) releaseConnection()
                }
            }).buildAsync()
        connecting = future
        future.addListener({
            if (connecting === future) {
                connecting = null
                val facade = runCatching { AppGraph.createPlaybackFacade(future.get(), viewModelScope) }.getOrNull()
                if (facade == null) MediaController.releaseFuture(future)
                connected.value = facade
                completion.complete(facade)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun command(action: suspend PlaybackControllerFacade.() -> Boolean) =
        dispatchCommand(awaitAuth = false, action = action)

    suspend fun runCommandResult(action: suspend PlaybackControllerFacade.() -> Boolean): Boolean {
        if (data.value != DataConnection.READY) return false
        connect()
        val facade = ready.await() ?: run {
            feedback.value = "播放服务连接失败，请重试"
            return false
        }
        return facade.action()
    }

    fun applyDefaultQualityToCurrent(preference: String) {
        val normalized = when (preference.lowercase()) {
            "high", "super" -> "hires"
            else -> preference.lowercase()
        }
        val order = listOf("hires", "flac", "320", "128")
        val preferredIndex = order.indexOf(normalized).takeIf { it >= 0 } ?: order.lastIndex
        command {
            val snapshot = state.value
            val currentTrack = snapshot.currentTrack ?: return@command false
            if (currentTrack.source !is PlaybackSource.Kugou) return@command false
            val available = currentTrack.qualities.map(String::lowercase).toSet()
            val target = order.drop(preferredIndex).firstOrNull { it in available }
                ?: order.firstOrNull { it in available }
                ?: return@command false
            if (snapshot.quality.equals(target, ignoreCase = true)) return@command true
            setQuality(target)
        }
    }

    private fun dispatchCommand(
        awaitAuth: Boolean,
        onSuccess: suspend () -> Unit = {},
        action: suspend PlaybackControllerFacade.() -> Boolean,
    ) {
        if (data.value != DataConnection.READY) return
        viewModelScope.launch {
            if (awaitAuth && started) {
                withTimeoutOrNull(AUTH_RESTORE_WAIT_MS) { authRestoreReady.await() }
            }
            connect()
            val facade = ready.await()
            if (facade == null) {
                feedback.value = "播放服务连接失败，请重试"
            } else if (facade.action()) {
                onSuccess()
            }
        }
    }

    private var queueAppendJob: Job? = null
    private val openPlayer = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    val playerRequests = openPlayer.receiveAsFlow()

    internal fun play(track: Track, tracks: List<Track>, continuation: TrackPageContinuation? = null) {
        radioJob?.cancel()
        queueAppendJob?.cancel()
        val needsAuth = track.source is PlaybackSource.Kugou
        dispatchCommand(
            awaitAuth = needsAuth,
            onSuccess = { scheduleQueueContinuation(track.id, tracks.size, continuation) },
        ) { playSelection(track, tracks) { openPlayer.trySend(Unit) } }
    }

    internal fun playAll(tracks: List<Track>, continuation: TrackPageContinuation? = null) {
        if (tracks.isEmpty()) return
        radioJob?.cancel()
        queueAppendJob?.cancel()
        val needsAuth = tracks.any { it.source is PlaybackSource.Kugou }
        dispatchCommand(
            awaitAuth = needsAuth,
            onSuccess = { scheduleQueueContinuation(tracks.first().id, tracks.size, continuation) },
        ) { playQueue(tracks.map(Track::id), 0) }
    }

    private fun scheduleQueueContinuation(
        anchorTrackId: String,
        initialCount: Int,
        continuation: TrackPageContinuation?,
    ) {
        if (continuation?.nextCursor == null) return
        queueAppendJob?.cancel()
        queueAppendJob = viewModelScope.launch {
            var cursor: String? = continuation.nextCursor
            var fetchedPages = 0
            var totalLoaded = initialCount
            val seenCursors = mutableSetOf<String>()
            while (cursor != null && fetchedPages < MAX_CONTINUATION_PAGES && totalLoaded < MAX_CONTINUATION_TRACKS) {
                if (!seenCursors.add(cursor)) break
                val page = withContext(Dispatchers.IO) { continuation.loadPage(cursor) }.getOrNull() ?: break
                fetchedPages++
                if (page.items.isNotEmpty()) {
                    AppGraph.directApi.rememberTracks(page.items)
                    val kept = PlaybackQueueRuntime.appendQueue(
                        tracks = page.items.map(Track::toQueueTrack),
                        anchorTrackId = anchorTrackId,
                    )?.await() ?: false
                    if (!kept) break
                    totalLoaded += page.items.size
                }
                cursor = page.nextCursor
            }
        }
    }

    private val feed = MutableStateFlow(BrowseFeeds())
    internal val browse = feed.asStateFlow()
    private val categoryPlaylistCache = java.util.concurrent.ConcurrentHashMap<Int, List<ContentCard>>()
    private var browseJob: kotlinx.coroutines.Job? = null
    private var browseOwner: String? = null

    internal fun cachedCategoryPlaylists(categoryId: Int): List<ContentCard>? = categoryPlaylistCache[categoryId]
    internal fun cacheCategoryPlaylists(categoryId: Int, cards: List<ContentCard>) {
        if (cards.isNotEmpty()) categoryPlaylistCache[categoryId] = cards
    }

    fun loadBrowse(user: String?) {
        if (browseJob != null && browseOwner == user) return
        browseOwner = user
        refreshBrowse()
    }

    fun retryBrowse() = refreshBrowse()

    private fun refreshBrowse() {
        browseJob?.cancel()
        categoryPlaylistCache.clear()
        feed.value = BrowseFeeds()
        browseJob = viewModelScope.launch {
            launch {
                val home = withContext(Dispatchers.IO) { music.home() }.getOrNull()
                feed.update { it.copy(home = home, homeReady = true) }
            }
            launch {
                val gallery = withContext(Dispatchers.IO) { content.gallery() }.getOrNull()
                feed.update { it.copy(gallery = gallery, galleryReady = true) }
            }
            launch {
                val all = withContext(Dispatchers.IO) { content.playlistCategories() }.getOrNull().orEmpty()
                val preferred = listOf("华语", "粤语", "欧美", "轻音乐", "流行", "民谣", "摇滚")
                val curated = (preferred.mapNotNull { label -> all.find { it.name == label } } + all)
                    .distinctBy { it.name }
                    .take(7)
                feed.update { it.copy(playlistCategories = curated) }
            }
            launch {
                val stations = withContext(Dispatchers.IO) { content.stations() }.getOrNull().orEmpty()
                feed.update { it.copy(stations = stations, radioReady = true) }
            }
        }
    }

    private var radioJob: kotlinx.coroutines.Job? = null
    fun playStation(station: RadioStation) {
        radioJob?.cancel()
        queueAppendJob?.cancel()
        radioJob = viewModelScope.launch {
            if (started) withTimeoutOrNull(AUTH_RESTORE_WAIT_MS) { authRestoreReady.await() }
            val tracks = withContext(Dispatchers.IO) { content.stationTracks(station) }.getOrNull().orEmpty()
            if (tracks.isEmpty()) notifyUser("电台暂时不可用，请稍后再试")
            else command { playQueue(tracks.map(Track::id).distinct(), 0) }
        }
    }

    fun playPrivateFm() {
        radioJob?.cancel()
        queueAppendJob?.cancel()
        radioJob = viewModelScope.launch {
            if (started) withTimeoutOrNull(AUTH_RESTORE_WAIT_MS) { authRestoreReady.await() }
            val tracks = withContext(Dispatchers.IO) { content.privateFm() }.getOrNull().orEmpty()
            if (tracks.isEmpty()) notifyUser("私人漫游暂时不可用，请稍后再试")
            else command { playQueue(tracks.map(Track::id).distinct(), 0) }
        }
    }

    fun logout() {
        queueAppendJob?.cancel()
        viewModelScope.launch {
            try {
                auth.logout()
                try {
                    PlaybackQueueRuntime.clear()?.await()
                } finally {
                    AppGraph.directApi.clearBindings()
                    withContext(NonCancellable + Dispatchers.IO) { AppGraph.playbackResumeStore.clear() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                feedback.value = "账号或播放记录清理失败，请重试"
            }
        }
    }

    fun notifyUser(text: String) { feedback.value = text }
    fun boundTrack(id: String): Track? = AppGraph.directApi.track(id)
    fun rememberTracks(tracks: List<Track>) { AppGraph.directApi.rememberTracks(tracks) }

    private val videoMatches = android.util.LruCache<String, String>(96)

    suspend fun matchingVideo(track: Track): String? {
        track.mvId?.let { return it }
        if (track.source !is PlaybackSource.Kugou) return null
        val key = track.favoriteKey()
        videoMatches.get(key)?.let { return it.ifBlank { null } }
        val artist = track.artists.firstOrNull() ?: return null
        val name = track.displayTitle().trim()
        val query = "$name $artist"
        val videos = withContext(Dispatchers.IO) { content.search(query, SearchCategory.MV, null) }
        val matches = videos.getOrNull() ?: return null
        val match = matches.items.firstOrNull { card ->
            val title = card.title.substringAfter(" - ").trim()
            title.equals(name, ignoreCase = true) &&
                (card.subtitle.equals(artist, ignoreCase = true) || card.title.substringBefore(" - ").equals(artist, ignoreCase = true))
        }?.id
        videoMatches.put(key, match.orEmpty())
        return match
    }

    private val addedFavorites = MutableStateFlow<List<Track>>(emptyList())
    val favoriteAdditions = addedFavorites.asStateFlow()
    private val liked = MutableStateFlow<Set<String>?>(null)
    val favoriteKeys = liked.asStateFlow()
    private var favoriteOwner: String? = null
    private var loaded = false
    private var favoritesJob: Job? = null
    private var favoritesFirstPage: CompletableDeferred<Boolean>? = null
    private val favoriteLock = kotlinx.coroutines.sync.Mutex()
    private val updating = mutableSetOf<Pair<String, String>>()

    suspend fun loadFavorites(user: String?) {
        val ready = favoriteLock.withLock {
            if (favoriteOwner != user) {
                favoritesJob?.cancel()
                favoritesJob = null
                favoritesFirstPage?.complete(false)
                favoritesFirstPage = null
                favoriteOwner = user
                loaded = false
                liked.value = null
                addedFavorites.value = emptyList()
            }
            if (user == null || loaded) return
            val existingReady = favoritesFirstPage
            if (favoritesJob?.isActive == true && existingReady != null) {
                existingReady
            } else {
                val firstPageGate = CompletableDeferred<Boolean>()
                favoritesFirstPage = firstPageGate
                favoritesJob = viewModelScope.launch {
                    val seen = mutableSetOf<String?>()
                    var cursor: String? = null
                    var firstPageDone = false
                    try {
                        do {
                            if (!seen.add(cursor)) break
                            val page = withContext(Dispatchers.IO) {
                                content.librarySection(LibrarySection.FAVORITE_SONGS, cursor)
                            }.getOrNull() ?: break
                            val pageIds = page.items.map { boundTrack(it.id)?.favoriteKey() ?: it.id }
                            if (favoriteOwner == user) {
                                liked.update { prev -> prev.orEmpty() + pageIds }
                                loaded = true
                                if (!firstPageDone) {
                                    firstPageDone = true
                                    firstPageGate.complete(true)
                                }
                            }
                            cursor = page.nextCursor
                        } while (cursor != null && favoriteOwner == user)
                        if (!firstPageDone) firstPageGate.complete(false)
                    } finally {
                        if (!firstPageGate.isCompleted) firstPageGate.complete(false)
                    }
                }
                firstPageGate
            }
        }
        ready.await()
    }

    fun toggleFavorite(track: Track, user: String) {
        val key = user to track.favoriteKey()
        if (!updating.add(key)) return
        viewModelScope.launch {
            try {
                loadFavorites(user)
                if (favoriteOwner != user) return@launch
                if (!loaded) { notifyUser("收藏同步失败，请重试"); return@launch }
                val add = key.second !in liked.value.orEmpty()
                val sourceHash = (track.source as? PlaybackSource.Kugou)?.hash
                val bindingCandidate = if (track.source is PlaybackSource.Kugou && sourceHash.isNullOrBlank()) {
                    boundTrack(track.id) ?: PlaybackQueueRuntime.currentSnapshot().queue
                        .firstOrNull { it.id == track.id }
                        ?.let { item ->
                            Track(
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
                } else {
                    track
                }
                if (bindingCandidate != null &&
                    (bindingCandidate.source !is PlaybackSource.Kugou || bindingCandidate.source.hash.isNotBlank())
                ) {
                    AppGraph.directApi.rememberTracks(listOf(bindingCandidate))
                }
                content.favoriteWithRequestId(java.util.UUID.randomUUID().toString(),
                    MutationTarget(ContentKind.SONG, track.id), add).fold({
                    if (favoriteOwner == user) {
                        val remaining = addedFavorites.value.filterNot { it.favoriteKey() == key.second }
                        addedFavorites.value = if (add) listOf(track) + remaining else remaining
                        liked.value = if (add) liked.value.orEmpty() + key.second else liked.value.orEmpty() - key.second
                        notifyUser(if (add) "已添加到红心收藏" else "已取消收藏")
                    }
                }, { cause ->
                    if (favoriteOwner == user) notifyUser(cause.message?.takeIf { cause is com.kutv.music.direct.KugouNetworkException }
                        ?: "收藏更新失败，请重试")
                })
            } finally { updating.remove(key) }
        }
    }

    fun handleMedia(event: android.view.KeyEvent): Boolean {
        val command: suspend com.kutv.music.application.playback.PlaybackControllerFacade.() -> Boolean =
            when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { -> toggle() }
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> { -> setPlaying(true) }
                android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> { -> setPlaying(false) }
                android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> { -> next() }
                android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { -> previous() }
                android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { -> seekBy(15_000L) }
                android.view.KeyEvent.KEYCODE_MEDIA_REWIND -> { -> seekBy(-15_000L) }
                else -> return false
            }
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) command(command)
        return true
    }

    fun dismissMessage() { feedback.value = null }

    private fun releaseConnection() {
        ready.complete(null)
        val pending = connecting
        connecting = null
        val facade = connected.value
        connected.value = null
        pending?.let(MediaController::releaseFuture)
        facade?.close()
    }

    override fun onCleared() { releaseConnection() }

    private companion object {
        const val AUTH_RESTORE_WAIT_MS = 6_000L
        const val MAX_CONTINUATION_PAGES = 20
        const val MAX_CONTINUATION_TRACKS = 500
    }
}
