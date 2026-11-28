package com.kutv.music

import androidx.test.platform.app.InstrumentationRegistry
import com.kutv.music.direct.KugouCrypto
import com.kutv.music.direct.content.*
import kotlinx.coroutines.runBlocking
import org.json.*
import org.junit.*

class PublicGalleryContractTest {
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
