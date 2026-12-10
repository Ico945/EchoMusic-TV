package com.kutv.music.ui

import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class KutvAppQualityMergeTest {
    @Test
    fun `mergeNowPlayingTrack preserves resolved qualities when bound catalog entry defaults to 128`() {
        val current = Track(
            id = "song-1",
            title = "晴天",
            artists = listOf("周杰伦"),
            album = "叶惠美",
            artworkUri = "",
            durationMs = 269_000L,
            qualities = listOf("128", "320", "flac", "hires"),
            source = PlaybackSource.Kugou("song-1", "HASH_CURRENT", preferredQuality = "320"),
        )
        val bound = Track(
            id = "song-1",
            title = "晴天",
            artists = listOf("周杰伦"),
            album = "",
            artworkUri = "https://imge.kugou.com/cover.jpg",
            durationMs = 269_000L,
            qualities = listOf("128"),
            source = PlaybackSource.Kugou("song-1", "HASH_BOUND", preferredQuality = "auto"),
        )

        val merged = mergeNowPlayingTrack(current, bound)

        assertEquals(listOf("128", "320", "flac", "hires"), merged.qualities)
        assertEquals("https://imge.kugou.com/cover.jpg", merged.artworkUri)
        assertEquals("叶惠美", merged.album)
    }

    @Test
    fun `mergeNowPlayingTrack falls back to bound qualities when current qualities are empty`() {
        val current = Track(
            id = "song-2",
            title = "七里香",
            artists = listOf("周杰伦"),
            album = "",
            artworkUri = "",
            durationMs = 0L,
            qualities = emptyList(),
            source = PlaybackSource.Kugou("song-2", "HASH"),
        )
        val bound = current.copy(qualities = listOf("128", "320"))

        val merged = mergeNowPlayingTrack(current, bound)

        assertEquals(listOf("128", "320"), merged.qualities)
    }
}
