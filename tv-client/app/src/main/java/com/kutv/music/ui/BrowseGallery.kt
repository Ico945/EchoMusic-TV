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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.core.model.*
import com.kutv.music.data.TvContentRepository
import com.kutv.music.ui.components.HomeHeroSkeleton
import com.kutv.music.ui.components.MediaPosterCard
import com.kutv.music.ui.components.MusicArtworkCard
import com.kutv.music.ui.components.PosterShelfSkeleton
import com.kutv.music.ui.components.TvQuickActionDialog
import com.kutv.music.ui.components.TvQuickMenuItem
import com.kutv.music.ui.components.TvStatePanel
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Detail { DAILY, CHART, PLAYLIST, ARTIST, ALBUM }

@Composable
internal fun BrowseDestination(
    page: TopDestination,
    feeds: BrowseFeeds,
    repo: TvContentRepository,
    play: (Track, List<Track>, TrackPageContinuation?) -> Unit,
    playAll: (List<Track>, TrackPageContinuation?) -> Unit,
    tune: (RadioStation) -> Unit,
    retry: () -> Unit,
    current: Track?,
    onResumeCurrent: () -> Unit = {},
    onPlayPrivateFm: () -> Unit = {},
    cachedCategoryPlaylists: (Int) -> List<ContentCard>? = { null },
    onCategoryPlaylistsLoaded: (Int, List<ContentCard>) -> Unit = { _, _ -> },
) {
    var detail by rememberSaveable { mutableStateOf<Detail?>(null) }
    var id by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var artwork by rememberSaveable { mutableStateOf("") }
    var origin by rememberSaveable { mutableStateOf("") }
    var returning by rememberSaveable { mutableStateOf(false) }
    val focus = LocalShellFocus.current
    val holder = rememberSaveableStateHolder()

    fun open(type: Detail, key: String, label: String, anchor: String, art: String = "") {
        focus?.top()
        origin = anchor
        id = key
        title = label
        artwork = art
        detail = type
        focus?.pendingEntry = true
    }

    BackHandler(enabled = detail != null) {
        focus?.top()
        returning = true
        detail = null
    }

    when (detail) {
        Detail.DAILY -> SongList(
            title = title,
            tracks = feeds.dailyTracks,
            onPlayAll = { playAll(feeds.dailyTracks, null) },
            play = { selected, list -> play(selected, list, null) },
            focusPlayAllFirst = true,
        )
        Detail.CHART, Detail.ARTIST -> key(id) {
            val isArtist = detail == Detail.ARTIST
            val artistDetail by produceState<ContentDetail?>(null, isArtist, id) {
                if (isArtist) {
                    value = withContext(Dispatchers.IO) { repo.detail(ContentKind.ARTIST, id) }.getOrNull()
                }
            }
            val loadPage: suspend (String?) -> Result<PagedResult<Track>> = { cursor ->
                if (detail == Detail.CHART) repo.ranking(id, cursor)
                else repo.artistTracks(id.removePrefix("artist:"), cursor)
            }
            PagedContentWithCursor(
                load = loadPage,
                id = Track::id,
            ) { tracks, nextCursor, footer ->
                val continuation = nextCursor?.let { TrackPageContinuation(it, loadPage) }
                SongList(
                    title = title,
                    tracks = tracks,
                    footer = footer,
                    onPlayAll = if (tracks.isNotEmpty()) ({ playAll(tracks, continuation) }) else null,
                    hasMore = nextCursor != null,
                    headerDetail = artistDetail,
                    artworkUrl = artwork,
                    play = { selected, list -> play(selected, list, continuation) },
                    focusPlayAllFirst = false,
                )
            }
        }
        Detail.PLAYLIST, Detail.ALBUM -> key(detail, id) {
            val isAlbum = detail == Detail.ALBUM
            val rawId = id.removePrefix(if (isAlbum) "album:" else "playlist:")
            val detailKind = if (isAlbum) ContentKind.ALBUM else ContentKind.PLAYLIST
            val headerDetail by produceState<ContentDetail?>(null, detailKind, rawId) {
                value = withContext(Dispatchers.IO) { repo.detail(detailKind, rawId) }.getOrNull()
            }
            val loadPage: suspend (String?) -> Result<PagedResult<Track>> = { cursor ->
                if (isAlbum) repo.albumTracks(rawId, cursor)
                else repo.playlistTracks(rawId, cursor)
            }
            PagedContentWithCursor(
                load = loadPage,
                id = Track::id,
            ) { tracks, nextCursor, footer ->
                val continuation = nextCursor?.let { TrackPageContinuation(it, loadPage) }
                SongList(
                    title = title,
                    tracks = tracks,
                    footer = footer,
                    onPlayAll = if (tracks.isNotEmpty()) ({ playAll(tracks, continuation) }) else null,
                    hasMore = nextCursor != null,
                    headerDetail = headerDetail,
                    artworkUrl = artwork,
                    play = { selected, list -> play(selected, list, continuation) },
                    focusPlayAllFirst = false,
                )
            }
        }
        null -> holder.SaveableStateProvider("gallery") {
            val anchor: (String) -> Modifier = { tag ->
                Modifier.testTag(tag).then(
                    if (returning && origin == tag) Modifier.composed {
                        val target = remember { FocusRequester() }
                        LaunchedEffect(target) {
                            withFrameNanos { }
                            if (target.requestFocus()) returning = false
                        }
                        Modifier.focusRequester(target)
                    } else Modifier
                )
            }
            val select: (ContentCard, String) -> Unit = { card, tag ->
                open(
                    when (card.kind) {
                        ContentKind.ARTIST -> Detail.ARTIST
                        ContentKind.ALBUM -> Detail.ALBUM
                        else -> Detail.PLAYLIST
                    },
                    card.detailId ?: card.id,
                    card.title,
                    tag,
                    card.artworkUrl,
                )
            }
            if (page == TopDestination.HOME) {
                HomeGallery(feeds, { t, q -> play(t, q, null) }, tune, select, anchor, retry, current, onResumeCurrent, onPlayPrivateFm) {
                    open(Detail.DAILY, "daily", "每日精选", "daily-hero")
                }
            } else {
                DiscoveryGallery(
                    feeds = feeds,
                    repo = repo,
                    chart = { chart, tag -> open(Detail.CHART, chart.id, chart.title, tag, chart.artworkUrl) },
                    open = select,
                    tune = tune,
                    anchor = anchor,
                    retry = retry,
                    cachedCategoryPlaylists = cachedCategoryPlaylists,
                    onCategoryPlaylistsLoaded = onCategoryPlaylistsLoaded,
                )
            }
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
                        focus.firstContent?.requestFocus() == true
                    ) {
                        focus.pendingEntry = false
                    }
                }
            }
        }
        focus?.scrollToEntry = enter
        onDispose { if (focus?.scrollToEntry === enter) focus.scrollToEntry = null }
    }
    return state
}

@Composable
private fun HomeGallery(
    feeds: BrowseFeeds,
    play: (Track, List<Track>) -> Unit,
    tune: (RadioStation) -> Unit,
    open: (ContentCard, String) -> Unit,
    anchor: (String) -> Modifier,
    retry: () -> Unit,
    current: Track?,
    onResumeCurrent: () -> Unit,
    onPlayPrivateFm: () -> Unit,
    openDaily: () -> Unit,
) {
    val home = feeds.home
    val daily = feeds.dailyTracks
    val newSongs = home?.shelves?.find { it.id == "new" }?.tracks.orEmpty()
    val historyTracks = home?.shelves?.find { it.id == "history" }?.tracks.orEmpty()
    val lists = feeds.shelfPlaylists
    val albums = feeds.gallery?.newAlbums.orEmpty()
    val stations = feeds.stations
    val fontFactor = LocalFontScale.current.factor
    val heroHeight = if (fontFactor > 1.05f) (144f * fontFactor).dp else 144.dp
    val quickHeight = (heroHeight - TvSpace.SM) / 2

    LazyColumn(
        Modifier.fillMaxSize().fadingListEdges().testTag("home-feed"),
        state = galleryScroll(),
        contentPadding = browsePadding(),
        verticalArrangement = Arrangement.spacedBy(TvSpace.LG),
    ) {
        item("hero") {
            if (daily.isEmpty()) {
                if (!feeds.homeReady) {
                    HomeHeroSkeleton(Modifier.padding(horizontal = TvSpace.SM).height(heroHeight))
                }
                return@item
            }
            val first = daily.first()
            val accentTint = LocalAlbumAccent.current
            val haloAlpha = if (glass.dark) 0.18f else 0.10f
            Row(
                Modifier.fillMaxWidth().padding(horizontal = TvSpace.SM),
                horizontalArrangement = Arrangement.spacedBy(TvSpace.LG),
            ) {
                GlassAction(
                    onClick = openDaily,
                    modifier = Modifier
                        .weight(1.62f)
                        .height(heroHeight)
                        .contentEdges(first = true)
                        .then(anchor("daily-hero")),
                    size = FocusSize.CARD,
                    surfaceStyle = SurfaceStyle.RAISED,
                    shapeOverride = heroShape,
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    listOf(accentTint.copy(alpha = haloAlpha), Color.Transparent),
                                )
                            )
                    ) {
                        Row(
                            Modifier.fillMaxSize().padding(horizontal = TvSpace.MD, vertical = TvSpace.SM),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AsyncArtwork(
                                first.artworkUri,
                                Modifier.size(116.dp).clip(RoundedCornerShape(TvRadius.MD)),
                            )
                            Column(
                                Modifier.padding(start = TvSpace.LG, end = TvSpace.XS),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "每日精选",
                                    color = glass.ink,
                                    fontSize = 26.sp,
                                    lineHeight = 32.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Caption("收录《${first.displayTitle()}》等 ${daily.size} 首今日推荐", lines = 2)
                                Row(
                                    modifier = Modifier
                                        .background(
                                            if (glass.dark) Color.Black.copy(alpha = 0.28f)
                                            else glass.ink.copy(alpha = 0.08f),
                                            pillShape,
                                        )
                                        .padding(horizontal = TvSpace.SM, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_play),
                                        contentDescription = null,
                                        modifier = Modifier.size(12.dp),
                                        tint = glass.accent,
                                    )
                                    Text(
                                        text = "立即聆听",
                                        color = glass.ink,
                                        fontSize = TvType.Body,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
                    val recent = current ?: historyTracks.firstOrNull()
                    val quick = recent ?: newSongs.firstOrNull() ?: first
                    val quickArtist = quick.artists.joinToString(" · ").takeIf(String::isNotBlank)
                    val quickLabel = when {
                        recent != null && quickArtist != null -> "继续收听 · $quickArtist"
                        recent != null -> "继续收听"
                        quickArtist != null -> "新声速听 · $quickArtist"
                        else -> "新声速听"
                    }
                    QuickCard(
                        label = quickLabel,
                        title = quick.displayTitle(),
                        image = quick.artworkUri,
                        modifier = Modifier.height(quickHeight).contentEdges(first = true, entry = false),
                    ) {
                        when {
                            current != null -> onResumeCurrent()
                            recent != null -> play(recent, historyTracks.ifEmpty { listOf(recent) })
                            else -> play(quick, newSongs)
                        }
                    }
                    val list = feeds.heroPlaylist
                    if (list != null) {
                        QuickCard(
                            label = "歌单精选",
                            title = list.title,
                            image = list.artworkUrl,
                            modifier = Modifier.height(quickHeight).then(anchor("quick-list")),
                        ) {
                            open(list, "quick-list")
                        }
                    } else {
                        stations.firstOrNull()?.let { station ->
                            QuickCard(
                                label = "电台直达",
                                title = station.title,
                                image = station.artwork,
                                modifier = Modifier.height(quickHeight),
                            ) { tune(station) }
                        }
                    }
                }
            }
        }
        if (lists.isNotEmpty()) item("playlists") {
            CardShelf("灵感乐辑", lists, "home-list", daily.isEmpty(), anchor, open)
        }
        if (newSongs.isNotEmpty()) item("songs") {
            ShelfTitle("新声首发")
            ShelfRow {
                itemsIndexed(newSongs, key = { _, song -> song.id }) { index, song ->
                    MusicArtworkCard(
                        track = song,
                        onClick = { play(song, newSongs) },
                        modifier = Modifier
                            .width(136.dp)
                            .testTag("release-" + song.id)
                            .contentEdges(
                                first = daily.isEmpty() && lists.isEmpty(),
                                entry = daily.isEmpty() && lists.isEmpty() && index == 0,
                            ),
                    )
                }
            }
        } else if (albums.isNotEmpty()) item("albums") {
            CardShelf("新声首发", albums, "home-album", daily.isEmpty() && lists.isEmpty(), anchor, open)
        }
        val hasAnyContent = daily.isNotEmpty() || lists.isNotEmpty() || albums.isNotEmpty() || stations.isNotEmpty() || newSongs.isNotEmpty()
        if (stations.isNotEmpty() || hasAnyContent) item("stations") {
            RadioShelf(
                stations = stations,
                tune = tune,
                first = daily.isEmpty() && lists.isEmpty() && albums.isEmpty() && newSongs.isEmpty(),
                onPlayPrivateFm = onPlayPrivateFm,
                firstHeroArt = "",
            )
        }
        if (!hasAnyContent) item {
            FeedStatus(feeds.homeReady && feeds.galleryReady && feeds.radioReady, retry)
        }
    }
}

@Composable
private fun QuickCard(label: String, title: String, image: String, modifier: Modifier, click: () -> Unit) {
    GlassAction(
        onClick = click,
        modifier = modifier.fillMaxWidth().heightIn(min = 66.dp),
        size = FocusSize.ROW,
        surfaceStyle = SurfaceStyle.QUIET,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = TvSpace.SM, vertical = TvSpace.XS),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncArtwork(image, Modifier.size(50.dp).clip(RoundedCornerShape(TvRadius.SM)))
            Column(
                Modifier.padding(start = TvSpace.SM, end = TvSpace.XS),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = label,
                    color = glass.accent,
                    fontSize = TvType.Body,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                CardTitle(title)
            }
        }
    }
}

@Composable
private fun DiscoveryGallery(
    feeds: BrowseFeeds,
    repo: TvContentRepository,
    chart: (RankingSummary, String) -> Unit,
    open: (ContentCard, String) -> Unit,
    tune: (RadioStation) -> Unit,
    anchor: (String) -> Modifier,
    retry: () -> Unit,
    cachedCategoryPlaylists: (Int) -> List<ContentCard>? = { null },
    onCategoryPlaylistsLoaded: (Int, List<ContentCard>) -> Unit = { _, _ -> },
) {
    val gallery = feeds.gallery
    val charts = gallery?.rankings.orEmpty()
    val lists = gallery?.newPlaylists.orEmpty()
    val categories by produceState(feeds.playlistCategories, repo, feeds.playlistCategories) {
        if (feeds.playlistCategories.isNotEmpty()) {
            value = feeds.playlistCategories
            return@produceState
        }
        val all = withContext(Dispatchers.IO) { repo.playlistCategories() }.getOrNull().orEmpty()
        val preferred = listOf("华语", "粤语", "欧美", "轻音乐", "流行", "民谣", "摇滚")
        value = (preferred.mapNotNull { label -> all.find { it.name == label } } + all).distinctBy { it.name }.take(7)
    }
    var category by rememberSaveable { mutableStateOf<Int?>(null) }
    var categoryAttempt by remember { mutableIntStateOf(0) }
    var categoryFailed by remember { mutableStateOf(false) }
    val localCache = remember { mutableMapOf<Int, List<ContentCard>>() }
    val filtered = key(category, lists, categoryAttempt) {
        val selected = category
        if (selected == null) {
            categoryFailed = false
            lists
        } else produceState<List<ContentCard>?>(localCache[selected] ?: cachedCategoryPlaylists(selected), selected, categoryAttempt) {
            if (value == null) {
                categoryFailed = false
                val result = withContext(Dispatchers.IO) { repo.categoryPlaylists(selected) }
                result.fold(
                    onSuccess = { loaded ->
                        value = loaded
                        if (loaded.isNotEmpty()) {
                            localCache[selected] = loaded
                            onCategoryPlaylistsLoaded(selected, loaded)
                        }
                    },
                    onFailure = {
                        categoryFailed = true
                        value = emptyList()
                    },
                )
            }
        }.value
    }
    var stablePlaylists by remember { mutableStateOf(lists) }
    LaunchedEffect(category, filtered, lists) {
        when {
            category == null -> stablePlaylists = lists
            filtered != null -> stablePlaylists = filtered
        }
    }
    val isLoadingCategory = category != null && filtered == null
    val visiblePlaylists = when {
        category == null -> lists
        filtered != null -> filtered
        else -> stablePlaylists
    }
    val grid = remember(visiblePlaylists) { visiblePlaylists.distinctBy { it.id }.chunked(5) }
    val posters = rememberLazyListState()

    LazyColumn(
        Modifier.fillMaxSize().fadingListEdges(),
        state = galleryScroll(posters),
        contentPadding = browsePadding(),
        verticalArrangement = Arrangement.spacedBy(TvSpace.LG),
    ) {
        item("charts") {
            if (charts.isEmpty()) {
                if (!feeds.galleryReady) PosterShelfSkeleton("官方榜单", count = 4)
                return@item
            }
            ShelfTitle("官方榜单")
            ShelfRow(posters) {
                itemsIndexed(charts, key = { _, c -> c.id }) { i, c ->
                    val tag = "chart-" + i
                    var artFailed by remember(c.artworkUrl) { mutableStateOf(c.artworkUrl.isBlank()) }
                    GlassAction(
                        onClick = { chart(c, tag) },
                        modifier = Modifier
                            .width(224.dp)
                            .semantics { contentDescription = c.title }
                            .then(anchor(tag))
                            .contentEdges(first = true, entry = i == 0),
                        size = FocusSize.CARD,
                        surfaceStyle = SurfaceStyle.QUIET,
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Box(Modifier.fillMaxWidth().height(126.dp)) {
                                AsyncArtwork(c.artworkUrl, Modifier.fillMaxSize()) { loaded, failed ->
                                    artFailed = !loaded && failed
                                }
                                if (artFailed) {
                                    Box(
                                        Modifier.fillMaxSize().background(
                                            Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))
                                        )
                                    )
                                    Text(
                                        text = c.title,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(horizontal = TvSpace.SM, vertical = TvSpace.XS),
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (c.previews.isNotEmpty()) {
                                Column(
                                    Modifier.padding(horizontal = TvSpace.SM, vertical = TvSpace.XS),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    c.previews.take(2).forEachIndexed { index, song ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
                                        ) {
                                            Text(
                                                text = "${index + 1}",
                                                color = glass.tertiary,
                                                fontSize = TvType.NumericMeta,
                                                style = TvType.TabularStyle,
                                            )
                                            Text(
                                                text = song,
                                                color = glass.secondary,
                                                fontSize = TvType.Body,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (lists.isNotEmpty()) item("categories") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(end = TvSpace.SM),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TvSpace.SM),
            ) {
                ShelfTitle("精选歌单")
                if (isLoadingCategory) {
                    Text(
                        text = "正在加载…",
                        color = glass.tertiary,
                        fontSize = TvType.Body,
                        lineHeight = TvType.BodyLine,
                        modifier = Modifier.padding(bottom = TvSpace.XXS),
                    )
                }
            }
            ShelfRow {
                items(listOf<PlaylistCategory?>(null) + categories, key = { it?.id ?: -1 }) { option ->
                    val isSelected = option?.id == category
                    GlassButton(
                        onClick = { category = option?.id },
                        modifier = Modifier
                            .widthIn(min = 76.dp)
                            .contentEdges(first = charts.isEmpty(), entry = charts.isEmpty() && option == null),
                        selected = isSelected,
                        emphasis = if (isSelected) ButtonEmphasis.PRIMARY else ButtonEmphasis.SECONDARY,
                    ) {
                        Text(
                            text = option?.name ?: "全部",
                            color = if (isSelected) glass.onAccent else glass.secondary,
                            fontSize = TvType.Body,
                            lineHeight = TvType.BodyLine,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        if (category != null && filtered != null && grid.isEmpty()) item {
            Column(
                Modifier.fillMaxWidth().padding(vertical = TvSpace.LG),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
            ) {
                Caption(
                    if (categoryFailed) "该分类歌单加载失败，请检查网络后重试" else "这个分类暂无歌单",
                )
                if (categoryFailed) {
                    GlassButton(
                        onClick = { categoryAttempt++ },
                        emphasis = ButtonEmphasis.PRIMARY,
                    ) {
                        Text("重试", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        items(grid, key = { "grid-" + it.first().id }) { row ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = TvSpace.SM),
                horizontalArrangement = Arrangement.spacedBy(TvSpace.LG),
            ) {
                row.forEach { card ->
                    val tag = "grid-" + card.id
                    CoverTile(card.title, card.artworkUrl, Modifier.weight(1f).then(anchor(tag))) {
                        open(card, tag)
                    }
                }
                repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (feeds.stations.isNotEmpty()) item("stations") {
            RadioShelf(feeds.stations, tune, charts.isEmpty() && lists.isEmpty())
        }
        val artists = gallery?.artists.orEmpty()
        if (artists.isNotEmpty()) item("artists") {
            CardShelf(
                title = "热门歌手",
                cards = artists,
                prefix = "artist",
                first = charts.isEmpty() && lists.isEmpty() && feeds.stations.isEmpty(),
                anchor = anchor,
                open = open,
                circularArtwork = true,
            )
        }
        if (charts.isEmpty() && lists.isEmpty() && feeds.stations.isEmpty() && artists.isEmpty()) item {
            FeedStatus(feeds.galleryReady && feeds.radioReady, retry)
        }
    }
}

@Composable
private fun RadioShelf(
    stations: List<RadioStation>,
    tune: (RadioStation) -> Unit,
    first: Boolean,
    onPlayPrivateFm: (() -> Unit)? = null,
    firstHeroArt: String = "",
) {
    ShelfTitle(if (onPlayPrivateFm != null) "漫游与电台" else "热门电台")
    ShelfRow {
        if (onPlayPrivateFm != null) {
            item("private-fm") {
                CoverTile(
                    title = "私人漫游",
                    image = firstHeroArt,
                    modifier = Modifier
                        .width(136.dp)
                        .testTag("station-private-fm")
                        .contentEdges(first = first, entry = first),
                    badge = "FM",
                    click = onPlayPrivateFm,
                )
            }
        }
        itemsIndexed(stations, key = { _, s -> s.id }) { i, s ->
            val isFirst = first && onPlayPrivateFm == null && i == 0
            CoverTile(
                title = s.title,
                image = s.artwork,
                modifier = Modifier
                    .width(136.dp)
                    .testTag("station-" + s.id)
                    .contentEdges(first = isFirst, entry = isFirst),
            ) { tune(s) }
        }
    }
}

@Composable
private fun CardShelf(
    title: String,
    cards: List<ContentCard>,
    prefix: String,
    first: Boolean,
    anchor: (String) -> Modifier,
    open: (ContentCard, String) -> Unit,
    circularArtwork: Boolean = false,
) {
    ShelfTitle(title)
    ShelfRow {
        itemsIndexed(cards, key = { _, c -> c.id }) { i, c ->
            val tag = "$prefix-${c.id}"
            CoverTile(
                title = c.title,
                image = c.artworkUrl,
                modifier = Modifier
                    .width(136.dp)
                    .then(anchor(tag))
                    .contentEdges(first = first, entry = first && i == 0),
                circularArtwork = circularArtwork,
            ) {
                open(c, tag)
            }
        }
    }
}

@Composable
private fun CoverTile(
    title: String,
    image: String,
    modifier: Modifier,
    circularArtwork: Boolean = false,
    badge: String? = null,
    click: () -> Unit,
) {
    var quickMenu by remember { mutableStateOf(false) }
    if (quickMenu) {
        TvQuickActionDialog(
            title = title,
            subtitle = "遥控器快捷操作",
            items = listOf(
                TvQuickMenuItem("立即打开", emphasized = true) { click() },
                TvQuickMenuItem("取消") {},
            ),
            onDismiss = { quickMenu = false },
        )
    }
    MediaPosterCard(
        title = title,
        imageUrl = image,
        onClick = click,
        modifier = modifier,
        circularArtwork = circularArtwork,
        badge = badge,
        onLongClick = { quickMenu = true },
    )
}

@Composable
private fun ShelfRow(state: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) {
    // 充足的上下左右内边距，确保 1.06f 焦点缩放及光晕阴影不被 LazyRow 边界裁切
    LazyRow(
        state = state,
        contentPadding = PaddingValues(horizontal = TvSpace.SM, vertical = TvSpace.SM),
        horizontalArrangement = Arrangement.spacedBy(TvSpace.MD),
        content = content,
    )
}

@Composable
private fun ShelfTitle(title: String) {
    Text(
        text = title,
        modifier = Modifier.padding(start = TvSpace.SM, bottom = TvSpace.XXS),
        color = glass.ink,
        fontSize = TvType.SectionTitle,
        lineHeight = TvType.SectionTitleLine,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun CardTitle(title: String) {
    Text(
        text = title,
        color = glass.ink,
        fontSize = TvType.Title,
        lineHeight = TvType.TitleLine,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Caption(text: String, lines: Int = 1) {
    Text(
        text = text,
        color = glass.secondary,
        fontSize = TvType.Body,
        lineHeight = TvType.BodyLine,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun FeedStatus(ready: Boolean, retry: () -> Unit) {
    if (ready) {
        TvStatePanel(
            iconRes = R.drawable.ic_music_note,
            title = "内容暂未加载",
            message = "请检查网络状态后重新获取推荐内容",
            actionLabel = "重新加载推荐",
            onAction = retry,
            actionModifier = Modifier.contentEdges(first = true, last = true),
            modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp),
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(TvSpace.LG)) {
            HomeHeroSkeleton(Modifier.padding(horizontal = TvSpace.SM).height(144.dp))
            PosterShelfSkeleton("灵感乐辑")
        }
    }
}
