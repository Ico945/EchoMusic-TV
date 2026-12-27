package com.kutv.music

import androidx.test.platform.app.InstrumentationRegistry
import com.kutv.music.core.model.ContentKind
import com.kutv.music.core.model.SearchCategory
import com.kutv.music.direct.KugouCrypto
import com.kutv.music.direct.content.*
import kotlinx.coroutines.runBlocking
import org.json.*
import org.junit.*

class PublicGalleryContractTest {
    @Test fun singerSearchAndSongCreditsReferToTheSameArtistPage() = runBlocking {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("kutvLiveKugou") == "true")
        AppGraph.initialize(InstrumentationRegistry.getInstrumentation().targetContext)
        val repo = AppGraph.tvContentRepository
        val name = "周杰伦"
        val artist = repo.search(name, SearchCategory.ARTIST, null).getOrThrow().items.first { it.title == name }
        val id = artist.id.removePrefix("artist:")
        val tracks = repo.search(name, SearchCategory.SONG, null).getOrThrow().items
            .mapNotNull { AppGraph.directApi.track(it.id) }
        Assert.assertTrue("A song credit should lead to the matching artist", tracks.any { it.artistIds[name] == id })
        Assert.assertEquals(name, repo.detail(ContentKind.ARTIST, id).getOrThrow().title)
        Assert.assertTrue(repo.artistTracks(id, null).getOrThrow().items.isNotEmpty())
    }

    @Test fun radioChartAndPlaylistFeedsCarryPlayableMetadata() = runBlocking {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("kutvLiveKugou") == "true")
        AppGraph.initialize(InstrumentationRegistry.getInstrumentation().targetContext)
        val api = KugouBrowseApi(AppGraph.httpClient) { KugouCrypto.deriveMid(AppGraph.deviceStore.getOrCreate().mid) }
        val chart = api.rankings()
        val stations = api.stations()
        val categories = BrowseMapper.playlistCategories(api.playlistCategories())
        Assert.assertTrue("Public categories must include selectable ids", categories.isNotEmpty())
        val filtered = BrowseMapper.cardPage(api.newPlaylists(1, categories.first().id),
            com.kutv.music.core.model.ContentKind.PLAYLIST, "")
        Assert.assertTrue(filtered.items.isNotEmpty())
        val station = BrowseMapper.stations(stations).first()
        val songs = api.stationTracks(station.id, station.type)
        Assert.assertTrue(BrowseMapper.stationTracks(songs).isNotEmpty())
        Assert.assertTrue(BrowseMapper.rankings(chart).any { it.previews.isNotEmpty() })
    }
}
