package com.kutv.music.ui

import com.kutv.music.core.model.*
import org.junit.Assert.assertEquals
import org.junit.Test

class UiModelsTest {

    @Test
    fun onlyTheVisibleHeroPlaylistIsExcludedFromTheHomeShelf() {
        val first = ContentCard("playlist:10", "精选", ContentKind.PLAYLIST)
        val second = first.copy(id = "playlist:11")
        val cards = listOf(first, second, first.copy(id = "10"))
        val gallery = ExploreContent(emptyList(), emptyList(), cards, emptyList(), emptyList())
        val song = Track("1", "每日歌曲", emptyList(), "", "", 1000, emptyList(), PlaybackSource.Local(""))
        val home = HomeContent(song, emptyList(), listOf(Shelf("daily", "每日推荐", listOf(song), Capability.AVAILABLE)))
        val feed = BrowseFeeds(home, gallery)
        assertEquals(first, feed.heroPlaylist)
        assertEquals(listOf(second), feed.shelfPlaylists)
        assertEquals(cards, feed.gallery!!.newPlaylists)
        val withoutHero = feed.copy(home = null)
        assertEquals(null, withoutHero.heroPlaylist)
        assertEquals(listOf(first, second), withoutHero.shelfPlaylists)
    }

    @Test
    fun topDestinationsMatchProductNavigationOrder() {
        assertEquals(
            listOf("推荐", "发现", "我的"),
            TopDestination.tabs.map { it.label },
        )
    }

    @Test
    fun playerModesMatchDemoOrder() {
        assertEquals(
            listOf("封面", "歌词", "队列"),
            PlayerViewMode.entries.map { it.label },
        )
    }

    @Test
    fun activeLyricFollowsPlaybackPositionAndHandlesEmptyInput() {
        val lines = listOf(
            TimedLyricLine(0L, 2_999L, "One"),
            TimedLyricLine(3_000L, 5_999L, "Two"),
            TimedLyricLine(6_000L, 8_999L, "Three"),
        )

        assertEquals(-1, activeLyricIndex(emptyList(), 5_000L))
        assertEquals(0, activeLyricIndex(lines, 0L))
        assertEquals(1, activeLyricIndex(lines, 5_500L))
        assertEquals(2, activeLyricIndex(lines, 9_500L))
    }

    @Test
    fun connectionErrorAlwaysExposesThreeRecoveryActions() {
        assertEquals(
            listOf(ConnectionAction.RETRY, ConnectionAction.EDIT_URL, ConnectionAction.USE_EXPERIENCE),
            ConnectionState.Error("offline").actions,
        )
    }
}
