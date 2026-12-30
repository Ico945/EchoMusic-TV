package com.kutv.music.ui

import com.kutv.music.core.model.*
import org.junit.Assert.assertEquals
import org.junit.Test

class UiModelsTest {
    @Test
    fun lyricEmphasisFollowsFractionalRowsInEitherDirection() {
        fun scale(offset: Float) = lyricEmphasis(kotlin.math.abs(offset), 1f, .88f, .81f, .76f)
        assertEquals(1f, scale(0f), .0001f)
        assertEquals(.94f, scale(-.5f), .0001f)
        assertEquals(.88f, scale(1f), .0001f)
        assertEquals(.845f, scale(1.5f), .0001f)
        assertEquals(.81f, scale(-2f), .0001f)
        assertEquals(.785f, scale(-2.5f), .0001f)
        assertEquals(.76f, scale(80f), .0001f)
    }

    @Test
    fun paginationReadsEachIncomingKeyOnceAndKeepsTheFirstItem() {
        var reads = 0
        val pages = PageItems<Pair<Int, String>> { reads++; it.first.toString() }
        val initial = pages.append(listOf(1 to "one", 1 to "duplicate", 2 to "two"))
        org.junit.Assert.assertSame(initial, pages.append(listOf(2 to "duplicate")))
        val next = pages.append(listOf(2 to "other", 3 to "three"))
        assertEquals(listOf(1 to "one", 2 to "two"), initial)
        assertEquals(initial + (3 to "three"), next)
        assertEquals(6, reads)
    }

    @Test
    fun longLyricsKeepTheLastSimultaneousLineAcrossSeeks() {
        val lines = List(4096) { TimedLyricLine(10L + it / 2 * 1000L, 0L, "line $it") }
        for (position in listOf(-1L, 9L, 10L, 11L, 1009L, 1010L, Long.MAX_VALUE, 42_012L, 0L)) {
            assertEquals(lines.indexOfLast { it.startMs <= position }, activeLyricIndex(lines, position))
        }
    }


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

    @Test
    fun playbackHighlightMatchesByIdOrCaseInsensitiveHash() {
        val highlight = com.kutv.music.ui.theme.PlaybackHighlight(
            currentTrackId = "100",
            currentTrackHash = "ABCDEF0123456789ABCDEF0123456789",
            isPlaying = true,
        )
        val sameId = Track("100", "A", emptyList(), "", "", 0, emptyList(), PlaybackSource.Local(""))
        val sameHashAlias = Track(
            "999",
            "A",
            emptyList(),
            "",
            "",
            0,
            emptyList(),
            PlaybackSource.Kugou("999", "abcdef0123456789abcdef0123456789"),
        )
        val other = Track(
            "200",
            "B",
            emptyList(),
            "",
            "",
            0,
            emptyList(),
            PlaybackSource.Kugou("200", "11111111111111111111111111111111"),
        )
        org.junit.Assert.assertTrue(highlight.matches(sameId))
        org.junit.Assert.assertTrue(highlight.matches(sameHashAlias))
        org.junit.Assert.assertFalse(highlight.matches(other))
    }

    @Test
    fun immersiveKeyTriageSeparatesDpadMediaMenuAndSystemKeys() {
        assertEquals(ImmersiveKeyDisposition.WAKE_AND_CONSUME, classifyImmersiveKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(ImmersiveKeyDisposition.WAKE_AND_CONSUME, classifyImmersiveKey(android.view.KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(ImmersiveKeyDisposition.MEDIA_AND_WAKE, classifyImmersiveKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(ImmersiveKeyDisposition.MEDIA_AND_WAKE, classifyImmersiveKey(android.view.KeyEvent.KEYCODE_MEDIA_NEXT))
        assertEquals(ImmersiveKeyDisposition.EXIT_IMMEDIATELY, classifyImmersiveKey(android.view.KeyEvent.KEYCODE_MENU))
        assertEquals(ImmersiveKeyDisposition.PASS_THROUGH, classifyImmersiveKey(android.view.KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(ImmersiveKeyDisposition.PASS_THROUGH, classifyImmersiveKey(android.view.KeyEvent.KEYCODE_BACK))
    }
}
