package com.kutv.music.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentContractTest {
    @Test
    fun `unknown search category is rejected`() {
        val rejected = runCatching { SearchCategory.valueOf("USER") }
        assertTrue(rejected.isFailure)
    }

    @Test
    fun `playlist detail exposes songs comments and introduction tabs`() {
        val detail = PlaylistDetail(
            id = "playlist:1",
            title = "夜晚歌单",
            tracks = PagedResult(emptyList()),
            introduction = "",
        )
        assertEquals(listOf("songs", "comments", "introduction"), detail.tabs)
    }

    @Test
    fun `artist detail keeps songs albums and mv tabs`() {
        val detail = ArtistDetail(
            id = "artist:9",
            title = "若把你",
            hotTracks = emptyList(),
        )
        assertEquals(listOf("songs", "albums", "mv"), detail.tabs)
    }

    @Test
    fun `library sections keep the approved order`() {
        assertEquals(
            listOf(
                "FAVORITE_SONGS",
                "FAVORITE_ARTISTS",
                "FAVORITE_USERS",
                "FAVORITE_ALBUMS",
                "FAVORITE_MVS",
                "HISTORY",
                "CLOUD",
                "PURCHASED_SONGS",
                "PURCHASED_ALBUMS",
                "CREATED_PLAYLISTS",
                "FAVORITE_PLAYLISTS",
            ),
            LibrarySection.entries.map(LibrarySection::name),
        )
    }

}
