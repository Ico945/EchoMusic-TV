package com.kutv.music.ui

import com.kutv.music.core.model.*
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BrowseFeedStoreTest {
    private var time = LocalDateTime.of(2026, 12, 26, 23, 58)
    private fun track(id: String) = Track(id, id, listOf("歌手"), "", "", 0, emptyList(), PlaybackSource.Local(""))
    private fun home(id: String) = HomeContent(
        track(id), emptyList(), listOf(Shelf("daily", "每日精选", listOf(track(id)), Capability.AVAILABLE)),
    )
    private fun gallery(id: String) = ExploreContent(
        emptyList(), emptyList(), listOf(ContentCard(id, id, ContentKind.PLAYLIST)), emptyList(), emptyList(),
    )
    private fun CoroutineScope.store(
        loadHome: suspend () -> Result<HomeContent> = { Result.success(home("today")) },
        loadGallery: suspend () -> Result<ExploreContent> = { Result.success(gallery("fresh")) },
    ) = BrowseFeedStore(
        this, loadHome, loadGallery,
        categories = { Result.success(listOf(PlaylistCategory(1, "华语"))) },
        stations = { Result.success(listOf(RadioStation("1", 1, "电台", ""))) },
        now = { time },
    )

    @Test fun shortResumeIsFreeButMidnightAndHourAndSeveralDaysAllReload() = runBlocking {
        var calls = 0
        val store = store(loadHome = { Result.success(home((++calls).toString())) })
        store.refresh(null)!!.join()
        time = time.plusMinutes(1)
        assertNull(store.refresh(null))
        time = time.plusMinutes(1)
        store.refresh(null)!!.join()
        assertEquals("2", store.state.value.dailyTracks.single().id)
        time = time.plusMinutes(59)
        assertNull(store.refresh(null))
        time = time.plusMinutes(1)
        store.refresh(null)!!.join()
        time = time.plusDays(4)
        store.refresh(null)!!.join()
        assertEquals(4, calls)
        assertEquals("4", store.state.value.dailyTracks.single().id)
    }

    @Test fun foregroundObservationRestartsAndKeepsOldRowsUntilReplaced() = runBlocking {
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        val pending = CompletableDeferred<Result<HomeContent>>()
        var calls = 0
        val store = store(loadHome = {
            if (++calls == 1) {
                first.complete(Unit)
                Result.success(home("old"))
            } else {
                second.complete(Unit)
                pending.await()
            }
        })
        val active = launch { store.observe("one") }
        first.await()
        store.refresh("one")?.join()
        active.cancelAndJoin()
        store.categoryCache[1] = store.state.value.gallery!!.newPlaylists
        time = time.plusDays(3)
        val resumed = launch { store.observe("one") }
        second.await()
        val refresh = store.refresh("one")!!
        assertSame(refresh, store.refresh("one"))
        assertTrue(store.categoryCache.isEmpty())
        assertEquals("old", store.state.value.dailyTracks.single().id)
        pending.complete(Result.success(home("new")))
        refresh.join()
        resumed.cancelAndJoin()
        assertEquals("new", store.state.value.dailyTracks.single().id)
        assertEquals(2, calls)
    }

    @Test fun transientFailureKeepsUsableSectionsAndRetriesSoon() = runBlocking {
        var failed = false
        val store = store(
            loadHome = { if (failed) error("offline") else Result.success(home("daily")) },
            loadGallery = {
                val data = gallery("playlist")
                Result.success(if (failed) data.copy(
                    newPlaylists = emptyList(),
                    rankings = listOf(RankingSummary("top", "最新榜单")),
                    failedSections = setOf(ExploreSection.NEW_PLAYLISTS),
                ) else data)
            },
        )
        store.refresh("one")!!.join()
        failed = true
        time = time.plusDays(1)
        store.refresh("one")!!.join()
        assertEquals("daily", store.state.value.dailyTracks.single().id)
        assertEquals("playlist", store.state.value.heroPlaylist?.id)
        assertEquals("top", store.state.value.gallery?.rankings?.single()?.id)
        assertNull(store.refresh("one"))
        time = time.plusMinutes(5)
        failed = false
        store.refresh("one")!!.join()
        assertNull(store.refresh("one"))
    }

    @Test fun missingDailyShelfIsRetriedEvenIfOtherHomeDataWasAvailableAtLaunch() = runBlocking {
        time = time.withHour(12)
        var calls = 0
        val store = store(loadHome = {
            val data = home("latest")
            Result.success(if (++calls == 1) data.copy(shelves = emptyList()) else data)
        })
        store.refresh(null)!!.join()
        assertTrue(store.state.value.dailyTracks.isEmpty())
        time = time.plusMinutes(4)
        assertNull(store.refresh(null))
        time = time.plusMinutes(1)
        store.refresh(null)!!.join()
        assertEquals("latest", store.state.value.dailyTracks.single().id)
        time = time.minusHours(1)
        store.refresh(null)!!.join()
        assertEquals(3, calls)
    }

    @Test fun switchingAccountsDiscardsPreviousDataAndCancelsOldRequests() = runBlocking {
        val pending = CompletableDeferred<Result<HomeContent>>()
        var next: suspend () -> Result<HomeContent> = { Result.success(home("private")) }
        val store = store(loadHome = { next() })
        store.refresh("first")!!.join()
        next = { pending.await() }
        time = time.plusDays(1)
        val old = store.refresh("first")!!
        next = { Result.failure(IllegalStateException("offline")) }
        val new = store.refresh("second")!!
        assertTrue(old.isCancelled)
        assertNull(store.state.value.home)
        pending.complete(Result.success(home("stale")))
        new.join()
        assertNull(store.state.value.home)
        assertTrue(store.state.value.homeReady)
    }
}
