package com.kutv.music.ui

import com.kutv.music.core.model.*
import java.time.Duration
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class BrowseFeeds(
    val home: HomeContent? = null,
    val gallery: ExploreContent? = null,
    val stations: List<RadioStation> = emptyList(),
    val playlistCategories: List<PlaylistCategory> = emptyList(),
    val homeReady: Boolean = false,
    val galleryReady: Boolean = false,
    val radioReady: Boolean = false,
    val revision: Long = 0,
) {
    val dailyTracks = home?.shelves?.find { it.id == "daily" }?.tracks.orEmpty().distinctBy(Track::id)

    private val playlists = gallery?.newPlaylists.orEmpty().distinctBy { (it.detailId ?: it.id).removePrefix("playlist:") }
    val heroPlaylist = playlists.firstOrNull()?.takeIf { dailyTracks.isNotEmpty() }
    val shelfPlaylists = if (heroPlaylist == null) playlists else playlists.drop(1)
}

/** Owned by the main-thread ViewModel. Only the foreground lifecycle schedules the next refresh. */
internal class BrowseFeedStore(
    private val scope: CoroutineScope,
    private val home: suspend () -> Result<HomeContent>,
    private val gallery: suspend () -> Result<ExploreContent>,
    private val categories: suspend () -> Result<List<PlaylistCategory>>,
    private val stations: suspend () -> Result<List<RadioStation>>,
    private val now: () -> LocalDateTime = { LocalDateTime.now() },
) {
    private val feed = MutableStateFlow(BrowseFeeds())
    val state = feed.asStateFlow()
    val categoryCache = mutableMapOf<Int, List<ContentCard>>()
    private var owner: String? = null
    private var job: Job? = null
    private var startedAt: LocalDateTime? = null
    private var incomplete = false

    suspend fun observe(user: String?) {
        while (currentCoroutineContext().isActive) {
            refresh(user)?.join()
            delay(nextRefreshMs(now()).coerceAtLeast(1))
        }
    }

    private fun nextRefreshMs(time: LocalDateTime): Long {
        val start = startedAt ?: return 0
        if (time < start || time.toLocalDate() != start.toLocalDate()) return 0
        val expiry = if (incomplete) start.plusMinutes(5) else start.plusHours(1)
        val midnight = start.toLocalDate().plusDays(1).atStartOfDay()
        return Duration.between(time, minOf(expiry, midnight)).toMillis()
    }

    fun retry() { refresh(owner, force = true) }

    fun refresh(user: String?, force: Boolean = false): Job? {
        val time = now()
        val switched = owner != user
        if (switched) {
            job?.cancel()
            owner = user
        } else {
            job?.takeIf { it.isActive }?.let { return it }
            if (!force && nextRefreshMs(time) > 0) return null
        }
        startedAt = time
        incomplete = false
        categoryCache.clear()
        val previous = if (switched) BrowseFeeds() else feed.value
        // Keep same-account shelves mounted while fresh data arrives, including after TV standby.
        feed.value = previous.copy(revision = feed.value.revision + 1)
        return scope.launch {
            launch {
                val updated = fetch(home)
                val missing = previous.home?.shelves.orEmpty().filter { shelf ->
                    shelf.id in listOf("daily", "new") && updated?.shelves?.none { it.id == shelf.id } == true
                }
                if (missing.isNotEmpty() || updated?.shelves?.none { it.id == "daily" } == true) {
                    incomplete = true
                }
                val result = updated?.copy(shelves = updated.shelves + missing) ?: previous.home
                feed.update { it.copy(home = result, homeReady = true) }
            }
            launch {
                val updated = fetch(gallery)
                if (updated != null && (updated.failedSections.isNotEmpty() || updated.newPlaylists.isEmpty())) {
                    incomplete = true
                }
                val result = updated?.keepAvailableSections(previous.gallery) ?: previous.gallery
                feed.update { it.copy(gallery = result, galleryReady = true) }
            }
            launch {
                val all = fetch(categories).orEmpty()
                val preferred = listOf("华语", "粤语", "欧美", "轻音乐", "流行", "民谣", "摇滚")
                val curated = (preferred.mapNotNull { label -> all.find { it.name == label } } + all)
                    .distinctBy { it.name }.take(7)
                feed.update { it.copy(playlistCategories = curated.ifEmpty { previous.playlistCategories }) }
            }
            launch {
                val updated = fetch(stations).orEmpty()
                feed.update { it.copy(stations = updated.ifEmpty { previous.stations }, radioReady = true) }
            }
        }.also { job = it }
    }

    private suspend fun <T> fetch(request: suspend () -> Result<T>): T? = try {
        withContext(Dispatchers.IO) { request().getOrThrow() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        incomplete = true
        null
    }
}

private fun ExploreContent.keepAvailableSections(old: ExploreContent?): ExploreContent =
    if (old == null) this else copy(
        newSongs = newSongs.ifEmpty { old.newSongs },
        newAlbums = newAlbums.ifEmpty { old.newAlbums },
        newPlaylists = newPlaylists.ifEmpty { old.newPlaylists },
        artists = artists.ifEmpty { old.artists },
        rankings = rankings.ifEmpty { old.rankings },
    )
