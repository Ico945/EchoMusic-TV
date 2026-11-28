package com.kutv.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.tv.material3.Text
import com.kutv.music.core.model.*
import com.kutv.music.data.TvContentRepository
import com.kutv.music.ui.components.MusicArtworkCard
import com.kutv.music.ui.theme.*

internal data class BrowseFeeds(
    val home: HomeContent? = null,
    val gallery: ExploreContent? = null,
    val stations: List<RadioStation> = emptyList(),
    val homeReady: Boolean = false,
    val galleryReady: Boolean = false,
    val radioReady: Boolean = false,
)

private enum class Detail { CHART, PLAYLIST, ARTIST, ALBUM }

@Composable
internal fun BrowseDestination(page: TopDestination, feeds: BrowseFeeds, repo: TvContentRepository,
    play: (Track, List<Track>) -> Unit, tune: (RadioStation) -> Unit, retry: () -> Unit,
    current: Track?) {
    var detail by rememberSaveable { mutableStateOf<Detail?>(null) }
    var id by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var origin by rememberSaveable { mutableStateOf("") }
    var returning by rememberSaveable { mutableStateOf(false) }
    val focus = LocalShellFocus.current
    val holder = rememberSaveableStateHolder()
    fun open(type: Detail, key: String, label: String, anchor: String) {
        focus?.top()
        origin = anchor
        id = key
        title = label
        detail = type
        focus?.pendingEntry = true
    }
    BackHandler(enabled = detail != null) {
        focus?.top()
        returning = true
        detail = null
    }
    when (detail) {
        Detail.CHART, Detail.ARTIST -> key(id) {
            PagedContent(load = { cursor -> if (detail == Detail.CHART) repo.ranking(id, cursor)
                else repo.artistTracks(id.removePrefix("artist:"), cursor) }, id = Track::id) { tracks, footer ->
                SongList(title, tracks, footer, play)
            }
        }
        Detail.PLAYLIST, Detail.ALBUM -> CollectionDetail(repo, if (detail == Detail.ALBUM) ContentKind.ALBUM
            else ContentKind.PLAYLIST, id, title, play)
        null -> holder.SaveableStateProvider("gallery") {
            val anchor: (String) -> Modifier = { tag ->
                Modifier.testTag(tag).then(if (returning && origin == tag) Modifier.composed {
                    val target = remember { FocusRequester() }
                    LaunchedEffect(target) {
                        withFrameNanos { }
                        if (target.requestFocus()) returning = false
                    }
                    Modifier.focusRequester(target)
                } else Modifier)
            }
            val select: (ContentCard, String) -> Unit = { card, tag ->
                open(when (card.kind) {
                    ContentKind.ARTIST -> Detail.ARTIST
                    ContentKind.ALBUM -> Detail.ALBUM
                    else -> Detail.PLAYLIST
                }, card.detailId ?: card.id, card.title, tag)
            }
            if (page == TopDestination.HOME) HomeGallery(feeds, play, tune, select, anchor, retry, current)
            else DiscoveryGallery(feeds, repo, { chart, tag -> open(Detail.CHART, chart.id, chart.title, tag) },
                select, tune, anchor, retry)
        }
    }
}

@Composable
private fun galleryScroll(firstRow: LazyListState? = null): LazyListState {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = LocalShellFocus.current
    DisposableEffect(focus, state) {
        val enter: () -> Unit = {
            val atStart = state.firstVisibleItemIndex == 0 && (firstRow?.firstVisibleItemIndex ?: 0) == 0
            if (atStart && focus?.firstContent?.requestFocus() == true) {
                focus.pendingEntry = false
            } else {
                focus?.pendingEntry = true
                val revision = focus?.entryRevision
                scope.launch {
                    state.scrollToItem(0)
                    firstRow?.scrollToItem(0)
                    withFrameNanos { }
                    if (focus != null && focus.pendingEntry && focus.entryRevision == revision &&
                        focus.firstContent?.requestFocus() == true) focus.pendingEntry = false
                }
            }
        }
        focus?.scrollToEntry = enter
        onDispose { if (focus?.scrollToEntry === enter) focus.scrollToEntry = null }
    }
    return state
}

@Composable
private fun HomeGallery(feeds: BrowseFeeds, play: (Track, List<Track>) -> Unit, tune: (RadioStation) -> Unit,
    open: (ContentCard, String) -> Unit, anchor: (String) -> Modifier, retry: () -> Unit,
    current: Track?) {
    val home = feeds.home
    val daily = remember(home) {
        val shelf = home?.shelves?.firstOrNull { it.id == "daily" } ?: home?.shelves?.firstOrNull { it.tracks.isNotEmpty() }
        shelf?.tracks.orEmpty().ifEmpty { listOfNotNull(home?.hero) }
    }
    val newSongs = home?.shelves?.find { it.id == "new" }?.tracks.orEmpty()
    val lists = feeds.gallery?.newPlaylists.orEmpty()
    val albums = feeds.gallery?.newAlbums.orEmpty()
    val stations = feeds.stations
    LazyColumn(Modifier.fillMaxSize().fadingListEdges().testTag("home-feed"), state = galleryScroll(), contentPadding = browsePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("hero") {
            if (daily.isEmpty()) {
                if (!feeds.homeReady) LoadingShelf("每日精选", 137)
                return@item
            }
            val first = daily.first()
            Row(horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                GlassAction({ play(first, daily) }, Modifier.weight(1.55f).height(137.dp)
                    .contentEdges(first = true).testTag("daily-hero"), size = FocusSize.CARD) {
                    Row(Modifier.fillMaxSize().padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsyncArtwork(first.artworkUri, Modifier.size(115.dp).clip(RoundedCornerShape(15.dp)))
                        Column(Modifier.padding(horizontal = 15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("为你推荐", color = glass.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text("每日精选", color = glass.ink, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                            Caption("从「" + first.displayTitle() + "」开始，听今天的 " + daily.size + " 首精选。", 2)
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    val recent = current ?: home?.shelves?.find { it.id == "history" }?.tracks?.firstOrNull()
                    val quick = recent ?: newSongs.firstOrNull() ?: first
                    QuickCard(if (recent != null) "继续收听" else "新声速听", quick.displayTitle(), quick.artworkUri,
                        Modifier.contentEdges(first = true, entry = false)) {
                        play(quick, if (recent != null) listOf(recent) else newSongs)
                    }
                    val list = lists.firstOrNull()
                    if (list != null) QuickCard("歌单精选", list.title, list.artworkUrl, anchor("quick-list")) {
                        open(list, "quick-list")
                    } else stations.firstOrNull()?.let { station ->
                        QuickCard("电台直达", station.title, station.artwork, Modifier) { tune(station) }
                    }
                }
            }
        }
        if (lists.isNotEmpty()) item("playlists") {
            CardShelf("灵感乐辑", lists, "home-list", daily.isEmpty(), anchor, open)
        }
        if (newSongs.isNotEmpty()) item("songs") {
            ShelfTitle("新声首发")
            ShelfRow { items(newSongs, key = Track::id) { song ->
                MusicArtworkCard(song, { play(song, newSongs) }, Modifier.testTag("release-" + song.id))
            } }
        } else if (albums.isNotEmpty()) item("albums") {
            CardShelf("新声首发", albums, "home-album", daily.isEmpty() && lists.isEmpty(), anchor, open)
        }
        if (stations.isNotEmpty()) item("stations") {
            RadioShelf(stations, tune, daily.isEmpty() && lists.isEmpty() && albums.isEmpty())
        }
        if (daily.isEmpty() && lists.isEmpty() && albums.isEmpty() && stations.isEmpty()) item {
            FeedStatus(feeds.homeReady && feeds.galleryReady && feeds.radioReady, retry)
        }
    }
}

@Composable
private fun QuickCard(label: String, title: String, image: String, modifier: Modifier, click: () -> Unit) {
    GlassAction(click, modifier.fillMaxWidth().height(64.dp), size = FocusSize.ROW) {
        Row(Modifier.fillMaxSize().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncArtwork(image, Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)))
            Column(Modifier.padding(horizontal = 12.dp)) {
                Text(label, color = glass.accent, fontSize = 12.sp)
                CardTitle(title)
            }
        }
    }
}

@Composable
private fun DiscoveryGallery(feeds: BrowseFeeds, repo: TvContentRepository, chart: (RankingSummary, String) -> Unit,
    open: (ContentCard, String) -> Unit, tune: (RadioStation) -> Unit, anchor: (String) -> Modifier, retry: () -> Unit) {
    val gallery = feeds.gallery
    val charts = gallery?.rankings.orEmpty()
    val lists = gallery?.newPlaylists.orEmpty()
    val categories by produceState(emptyList<PlaylistCategory>(), repo) {
        val all = withContext(Dispatchers.IO) { repo.playlistCategories() }.getOrNull().orEmpty()
        val preferred = listOf("华语", "粤语", "欧美", "轻音乐", "流行", "民谣", "摇滚")
        value = (preferred.mapNotNull { label -> all.find { it.name == label } } + all).distinctBy { it.name }.take(7)
    }
    var category by rememberSaveable { mutableStateOf<Int?>(null) }
    val cache = remember { mutableMapOf<Int, List<ContentCard>>() }
    val filtered = key(category, lists) {
        val selected = category
        if (selected == null) lists else produceState<List<ContentCard>?>(cache[selected], selected) {
            if (value == null) {
                value = withContext(Dispatchers.IO) { repo.categoryPlaylists(selected) }.getOrNull().orEmpty()
                if (!value.isNullOrEmpty()) cache[selected] = value.orEmpty()
            }
        }.value
    }
    val grid = remember(filtered) { filtered.orEmpty().distinctBy { it.id }.chunked(5) }
    val posters = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().fadingListEdges(), state = galleryScroll(posters), contentPadding = browsePadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("charts") {
            if (charts.isEmpty()) {
                if (!feeds.galleryReady) LoadingShelf("官方榜单", 140)
                return@item
            }
            ShelfTitle("官方榜单")
            ShelfRow(posters) { itemsIndexed(charts, key = { _, c -> c.id }) { i, c ->
                val tag = "chart-" + i
                GlassAction({ chart(c, tag) }, Modifier.width(202.dp).then(anchor(tag))
                    .contentEdges(first = true, entry = i == 0), size = FocusSize.CARD) {
                    Column(Modifier.fillMaxWidth()) {
                        Box(Modifier.fillMaxWidth().height(91.dp)) {
                            AsyncArtwork(c.artworkUrl, Modifier.fillMaxSize())
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .76f)))))
                            Text(c.title, Modifier.align(Alignment.BottomStart).padding(start = 13.dp, bottom = 8.dp),
                                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp, maxLines = 1)
                        }
                        if (c.previews.isNotEmpty()) Column(Modifier.padding(horizontal = 13.dp, vertical = 7.dp)) {
                            c.previews.take(2).forEachIndexed { index, song -> Caption("${index + 1}   $song") }
                        }
                    }
                }
            } }
        }
        if (lists.isNotEmpty()) item("categories") {
            ShelfTitle("精选歌单")
            ShelfRow { items(listOf<PlaylistCategory?>(null) + categories) { option ->
                GlassButton({ category = option?.id }, Modifier.contentEdges(first = charts.isEmpty(), entry = charts.isEmpty() && option == null),
                    selected = option?.id == category) { Text(option?.name ?: "全部", color = glass.ink, fontSize = 14.sp) }
            } }
        }
        if (category != null && grid.isEmpty()) item {
            Box(Modifier.fillMaxWidth().height(95.dp), contentAlignment = Alignment.Center) {
                Caption(if (filtered == null) "正在加载歌单…" else "这个分类暂无歌单")
            }
        }
        items(grid, key = { "grid-" + it.first().id }) { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { card ->
                    val tag = "grid-" + card.id
                    CoverTile(card.title, card.artworkUrl, Modifier.weight(1f).then(anchor(tag))) { open(card, tag) }
                }
                repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (feeds.stations.isNotEmpty()) item("stations") { RadioShelf(feeds.stations, tune, charts.isEmpty() && lists.isEmpty()) }
        val artists = gallery?.artists.orEmpty()
        if (artists.isNotEmpty()) item("artists") {
            CardShelf("热门歌手", artists, "artist", charts.isEmpty() && lists.isEmpty() && feeds.stations.isEmpty(), anchor, open)
        }
        if (charts.isEmpty() && lists.isEmpty() && feeds.stations.isEmpty() && artists.isEmpty()) item {
            FeedStatus(feeds.galleryReady && feeds.radioReady, retry)
        }
    }
}

@Composable
private fun RadioShelf(stations: List<RadioStation>, tune: (RadioStation) -> Unit, first: Boolean) {
    ShelfTitle("热门电台")
    ShelfRow { itemsIndexed(stations, key = { _, s -> s.id }) { i, s ->
        CoverTile(s.title, s.artwork, Modifier.width(132.dp).testTag("station-" + s.id).contentEdges(first = first, entry = first && i == 0)) { tune(s) }
    } }
}

@Composable
private fun CardShelf(title: String, cards: List<ContentCard>, prefix: String, first: Boolean,
    anchor: (String) -> Modifier, open: (ContentCard, String) -> Unit) {
    ShelfTitle(title)
    ShelfRow { itemsIndexed(cards, key = { _, c -> c.id }) { i, c ->
        val tag = "$prefix-${c.id}"
        CoverTile(c.title, c.artworkUrl, Modifier.width(132.dp).then(anchor(tag)).contentEdges(first = first, entry = first && i == 0)) {
            open(c, tag)
        }
    } }
}

@Composable
private fun CoverTile(title: String, image: String, modifier: Modifier, click: () -> Unit) {
    GlassAction(click, modifier, size = FocusSize.CARD) {
        Column(Modifier.fillMaxWidth().padding(6.dp)) {
            AsyncArtwork(image, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)))
            Box(Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) { CardTitle(title) }
        }
    }
}

@Composable
private fun ShelfRow(state: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) {
    LazyRow(state = state, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
private fun ShelfTitle(title: String) {
    Text(title, Modifier.padding(start = 6.dp), color = glass.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun CardTitle(title: String) {
    Text(title, color = glass.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Caption(text: String, lines: Int = 1) {
    Text(text, color = glass.secondary, fontSize = 13.sp, lineHeight = 17.sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun LoadingShelf(title: String, height: Int) {
    Box(Modifier.fillMaxWidth().height(height.dp).glassSurface().padding(16.dp), contentAlignment = Alignment.BottomStart) {
        ShelfTitle(title)
    }
}

@Composable
private fun FeedStatus(ready: Boolean, retry: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
        if (ready) GlassButton(retry, Modifier.contentEdges(first = true, last = true)) { Text("重新加载推荐") }
        else Text("正在准备音乐…", color = glass.secondary)
    }
}
