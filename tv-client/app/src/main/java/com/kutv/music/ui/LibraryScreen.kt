package com.kutv.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.kutv.music.core.model.*
import com.kutv.music.data.TvContentRepository
import com.kutv.music.direct.KugouAccount
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The next page starts when the footer enters the viewport. Existing rows keep their focus nodes. */
@Composable
internal fun <T> PagedContent(load: suspend (String?) -> Result<PagedResult<T>>, id: (T) -> String,
    body: @Composable (List<T>, (@Composable () -> Unit)?) -> Unit) {
    val request by rememberUpdatedState(load)
    var items by remember { mutableStateOf(emptyList<T>()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val seen = remember { mutableSetOf<String?>() }
    val footer: @Composable () -> Unit = {
        LaunchedEffect(cursor, attempt) {
            withContext(Dispatchers.IO) { request(cursor) }.fold({ page ->
                seen.add(cursor)
                items = (items + page.items).distinctBy(id)
                more = page.nextCursor != null && page.nextCursor !in seen
                cursor = page.nextCursor
            }, { cause ->
                error = when (cause) {
                    is com.kutv.music.direct.KugouNetworkException -> cause.message
                    is com.kutv.music.data.DirectLoginRequiredException -> "请到账号页重新扫码登录"
                    is com.kutv.music.direct.content.LibraryReadException -> when (cause.stage) {
                        com.kutv.music.direct.content.LibraryReadException.Stage.UPSTREAM_STATUS -> "酷狗未能读取当前账号的歌单"
                        else -> "酷狗歌单数据暂时无法读取"
                    }
                    else -> "内容暂时无法读取"
                } ?: "内容暂时无法读取"
            })
        }
        if (error != null) Column(horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(error.orEmpty(), color = glass.secondary)
            GlassButton({ error = null; attempt++ }, Modifier.contentEdges(first = items.isEmpty(), last = true)) { Text("重新加载") }
        }
        else Text("正在加载…", color = glass.secondary, modifier = Modifier.padding(10.dp))
    }
    body(items, if (more) footer else null)
}

@Composable
internal fun CollectionGrid(cards: List<ContentCard>, open: (ContentCard) -> Unit, footer: (@Composable () -> Unit)?) {
    if (cards.isEmpty() && footer == null) { EmptyContent("这里还没有收藏"); return }
    LazyVerticalGrid(GridCells.Adaptive(145.dp), Modifier.fillMaxSize().fadingListEdges(), contentPadding = browsePadding(),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(cards, key = { _, c -> c.id }) { i, card ->
            GlassAction({ open(card) }, Modifier.fillMaxWidth().contentEdges(first = i == 0), size = FocusSize.CARD) {
                Column(Modifier.fillMaxWidth().padding(9.dp)) {
                    AsyncArtwork(card.artworkUrl, Modifier.fillMaxWidth().height(82.dp).clip(glassShape))
                    Text(card.title, Modifier.padding(5.dp), color = glass.ink, fontSize = 16.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (footer != null) item(span = { GridItemSpan(maxLineSpan) }) { footer() }

    }
}

@Composable
internal fun CollectionDetail(repo: TvContentRepository, kind: ContentKind, id: String, title: String,
    play: (Track, List<Track>) -> Unit) = key(kind, id) {
    // Cards use typed route ids; repository endpoints take the underlying KuGou id.
    val rawId = id.removePrefix(if (kind == ContentKind.ALBUM) "album:" else "playlist:")
    PagedContent(load = { cursor -> if (kind == ContentKind.ALBUM) repo.albumTracks(rawId, cursor)
        else repo.playlistTracks(rawId, cursor) }, id = Track::id) { tracks, footer -> SongList(title, tracks, footer, play = play) }
}

private val sections = listOf(LibrarySection.FAVORITE_SONGS to "红心收藏", LibrarySection.HISTORY to "最近播放",
    LibrarySection.CREATED_PLAYLISTS to "自建歌单", LibrarySection.FAVORITE_PLAYLISTS to "收藏歌单", LibrarySection.FAVORITE_ALBUMS to "收藏专辑")

@Composable
internal fun LibraryScreen(model: NativeMusicViewModel, account: KugouAccount?, login: () -> Unit) {
    val focus = LocalShellFocus.current
    var section by rememberSaveable { mutableStateOf<LibrarySection?>(null) }
    var collection by rememberSaveable { mutableStateOf<String?>(null) }
    var collectionTitle by rememberSaveable { mutableStateOf("") }
    val active = section
    val title = sections.find { it.first == active }?.second.orEmpty()
    val liked by model.favoriteKeys.collectAsState()
    val additions by model.favoriteAdditions.collectAsState()
    BackHandler(enabled = active != null) {
        focus?.pendingEntry = true
        if (collection != null) collection = null else section = null
    }
    if (active == null) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("我的音乐", color = glass.ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            GlassAction(login, Modifier.fillMaxWidth().contentEdges(first = true), size = FocusSize.CARD) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    account?.avatarUrl?.let { AsyncArtwork(it, Modifier.size(54.dp).clip(pillShape)); Spacer(Modifier.width(14.dp)) }
                    Column { Text(account?.nickname ?: "登录酷狗账号", color = glass.ink, fontSize = 22.sp)
                        Text(if (account == null) "扫码登录解锁完整曲库与收藏" else "管理账号", color = glass.secondary, fontSize = 15.sp) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                sections.forEach { (dest, label) -> GlassAction({
                    if (account == null) login() else { focus?.pendingEntry = true; section = dest }
                }, Modifier.weight(1f).height(79.dp).contentEdges(last = true), size = FocusSize.CARD) {
                    Text(label, color = glass.ink, fontSize = 16.sp)
                } }
            }
        }
    } else if (collection != null) {
        CollectionDetail(model.content, if (active == LibrarySection.FAVORITE_ALBUMS) ContentKind.ALBUM else ContentKind.PLAYLIST,
            collection!!, collectionTitle, model::play)
    } else key(active) {
        PagedContent(load = { model.content.librarySection(active, it) }, id = ContentCard::id) { cards, footer ->
            if (active == LibrarySection.HISTORY || active == LibrarySection.FAVORITE_SONGS) {
                val tracks = remember(cards, liked, additions) {
                    val page = cards.mapNotNull { model.boundTrack(it.id) }
                    if (active == LibrarySection.HISTORY) page else (additions + page)
                        .filter { liked?.contains(it.favoriteKey()) != false }
                        .distinctBy { it.favoriteKey() }
                }
                SongList(title, tracks, footer, play = model::play)
            } else Column {
                Box(Modifier.padding(horizontal = 16.dp)) { DetailTitle(title) }
                CollectionGrid(cards, { card -> collection = card.detailId ?: card.id; collectionTitle = card.title; focus?.pendingEntry = true }, footer)
            }
        }
    }
}
