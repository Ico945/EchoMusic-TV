package com.kutv.music.ui

import com.kutv.music.application.playback.toQueueTrack
import com.kutv.music.core.model.ContentCard
import com.kutv.music.core.model.ContentKind
import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.direct.KugouTrackMapper
import com.kutv.music.direct.content.BrowseMapper
import com.kutv.music.player.toDomainTrack
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ArtistNavigationTest {
    private fun track(fields: String) = checkNotNull(KugouTrackMapper.map(JSONObject(fields).put("hash", "sample")))

    @Test fun searchCreditsKeepNamesAndIdsThroughQueueProjection() {
        val track = track("""{"SingerName":"甲、乙","Singers":[{"name":"甲","id":12},{"name":"乙","id":"14"}]}""")
        val expected = listOf(ArtistLink("甲", "12"), ArtistLink("乙", "14"))
        assertEquals(expected, track.artistLinks())
        assertEquals(expected, track.toQueueTrack().toDomainTrack().artistLinks())
        assertEquals(expected, mergeNowPlayingTrack(track, track.copy(artistIds = emptyMap())).artistLinks())
    }

    @Test fun structuredCreditsDoNotSplitBandNamesOrDropCollaborators() {
        val band = track("""{"authors":[{"author_name":"AC/DC","author_id":93}]}""")
        assertEquals(listOf(ArtistLink("AC/DC", "93")), band.artistLinks())
        val duet = track("""{"singername":"甲、乙","authors":[{"author_name":"甲","author_id":"12"}]}""")
        assertEquals(listOf(ArtistLink("甲", "12"), ArtistLink("乙", null)), duet.artistLinks())
        val unknown = track("""{"singername":"甲、乙","singerid":9}""")
        assertTrue(unknown.artistIds.isEmpty())
        assertTrue(track("""{"singername":"甲","singerid":0}""").artistIds.isEmpty())
        assertTrue(track("""{"title":"音乐"}""").artistLinks().isEmpty())
    }

    @Test fun conflictingStructuredCreditsCannotBeOverriddenByAFlatSingerId() {
        val song = track("""{"singerid":22,"Singers":[{"name":"同名","id":22},{"name":"同名","id":23}]}""")
        assertEquals(listOf(ArtistLink("同名", null)), song.artistLinks())
    }

    @Test fun privateDriveLabelsAreNotUsedAsSearchTerms() {
        val item = track("""{"singername":"我的家庭存储"}""")
        val remote = PlaybackSource.WebDav("nas", "/music/单曲.flac")
        assertTrue(item.copy(source = remote).artistLinks().isEmpty())
        val song = item.copy(artists = listOf("演唱者"), source = remote.copy(remotePath = "/music/演唱者 - 单曲.flac"))
        assertEquals(listOf(ArtistLink("演唱者", null)), song.artistLinks())
    }

    @Test fun fallbackRequiresASingleExactArtistMatch() {
        val artist = ContentCard("artist:10", "Artist", ContentKind.ARTIST)
        val other = artist.copy(id = "artist:11", title = "Artist Band")
        val album = artist.copy(kind = ContentKind.ALBUM)
        assertEquals(artist, listOf(other, album, artist).uniqueArtistNamed(" ARTIST "))
        assertNull(listOf(other, album).uniqueArtistNamed("Artist"))
        assertNull(listOf(artist, artist.copy(id = "artist:22")).uniqueArtistNamed("Artist"))
    }

    @Test fun duplicateSearchRowsStillExposeNextPage() {
        val rows = JSONArray()
        repeat(30) { i -> rows.put(JSONObject().put("AuthorId", 1 + i % 29).put("AuthorName", "甲$i").put("AudioCount", 110)) }
        val response = JSONObject().put("data", JSONObject().put("lists", rows).put("total", 33))
        val page = BrowseMapper.cardPage(response, ContentKind.ARTIST, "artist:", 1)
        assertEquals(29, page.items.size)
        assertEquals("110 首歌曲", page.items.first().subtitle)
        assertEquals("2", page.nextCursor)
    }
}
