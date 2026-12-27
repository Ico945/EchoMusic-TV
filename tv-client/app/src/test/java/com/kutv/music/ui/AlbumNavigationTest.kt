package com.kutv.music.ui

import com.kutv.music.application.playback.toQueueTrack
import com.kutv.music.core.model.ContentCard
import com.kutv.music.core.model.ContentKind
import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.direct.KugouTrackMapper
import com.kutv.music.player.toDomainTrack
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AlbumNavigationTest {
    private fun song(fields: String) = checkNotNull(KugouTrackMapper.map(JSONObject(fields).put("hash", "fixture")))

    @Test fun albumIdSurvivesQueueProjectionAndSparseCatalogUpdates() {
        val track = song("""{"AlbumID":"123","AlbumName":"夜航","SingerName":"甲"}""")
        val queued = track.toQueueTrack().toDomainTrack()
        val sparse = song("""{"album_id":0,"singername":"甲"}""")
        val expected = PlayerCollection.Album("夜航", "123", listOf("甲"), "")
        assertEquals(expected, queued.albumLink())
        assertEquals(expected, mergeNowPlayingTrack(queued, sparse).albumLink())
        assertEquals(expected, mergeNowPlayingTrack(sparse, track).albumLink())
    }

    @Test fun missingOrInvalidIdAllowsNameLookupAndIdAloneIsEnough() {
        val track = song("""{"base":{"album_id":"77"},"album_info":{"albumname":"旧唱片"}}""")
        assertEquals("旧唱片", track.albumLink()?.name)
        assertEquals("77", track.albumLink()?.id)
        assertEquals("77", track.copy(album = "").albumLink()?.id)
        for (invalid in listOf("0", "-1", "", "null", "   ")) {
            val partial = song("""{"album_id":"$invalid","albumname":"夜航"}""")
            assertEquals("夜航", partial.albumLink()?.name)
            assertNull(partial.albumLink()?.id)
        }
    }

    @Test fun privateDriveLabelsAndPlaceholdersAreNeverSearchedAsAlbums() {
        val track = song("""{"album_name":"工作目录"}""")
        assertNull(track.copy(source = PlaybackSource.WebDav("nas", "/工作目录/单曲.flac")).albumLink())
        for (name in listOf("酷狗云盘", "未知专辑", "Unknown Album", "null", "  ")) {
            assertNull(track.copy(album = name).albumLink())
        }
    }

    @Test fun exactAlbumAndArtistBreakTiesWithoutGuessingBetweenEditions() {
        val album = song("""{"album_name":"夜航","singername":"甲、乙"}""").albumLink()!!
        val record = ContentCard("album:1", "夜航", ContentKind.ALBUM, subtitle = "乙")
        val other = record.copy(id = "album:2", subtitle = "丙")
        val edition = record.copy(id = "album:3", subtitle = "甲、乙")
        assertEquals(record, listOf(other, record).uniqueAlbumFor(album))
        assertNull(listOf(record, edition).uniqueAlbumFor(album))
        assertNull(listOf(other).uniqueAlbumFor(album))
        assertNull(listOf(record.copy(title = "夜航 Live")).uniqueAlbumFor(album))
        assertNull(listOf(record.copy(kind = ContentKind.ARTIST)).uniqueAlbumFor(album))
        assertNotNull(listOf(record.copy(subtitle = "")).uniqueAlbumFor(album))
    }
}
