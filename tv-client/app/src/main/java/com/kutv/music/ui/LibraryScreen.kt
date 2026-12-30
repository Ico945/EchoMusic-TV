package com.kutv.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.core.model.*
import com.kutv.music.data.TvContentRepository
import com.kutv.music.direct.KugouAccount
import com.kutv.music.ui.components.MediaPosterCard
import com.kutv.music.ui.components.TrackListSkeleton
import com.kutv.music.ui.components.TvStatePanel
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Remember IDs only for this paged view. An append never re-reads old row IDs. */
internal class PageItems<T>(private val id: (T) -> String) {
    private val seen = HashSet<String>()
    var items: List<T> = emptyList()
        private set

    fun append(page: List<T>): List<T> {
        val added = page.filter { seen.add(id(it)) }
        if (added.isNotEmpty()) items = if (items.isEmpty()) added else items + added
        return items
    }
}

/** The next page starts when the footer enters the viewport. Existing rows keep their focus nodes. */
@Composable
internal fun <T> PagedContent(
    load: suspend (String?) -> Result<PagedResult<T>>,
    id: (T) -> String,
    body: @Composable (List<T>, (@Composable () -> Unit)?) -> Unit,
) {
    PagedContentWithCursor(load = load, id = id) { items, _, footer ->
        body(items, footer)
    }
}

/** The next page starts when the footer enters the viewport. Existing rows keep their focus nodes. */
@Composable
internal fun <T> PagedContentWithCursor(
    load: suspend (String?) -> Result<PagedResult<T>>,
    id: (T) -> String,
    initialItems: List<T> = emptyList(),
    initialCursor: String? = null,
    initialMore: Boolean = true,
    onStateChanged: ((List<T>, String?, Boolean) -> Unit)? = null,
    body: @Composable (List<T>, String?, (@Composable () -> Unit)?) -> Unit,
) {
    val request by rememberUpdatedState(load)
    val pages = remember { PageItems(id) }
    var items by remember { mutableStateOf(pages.append(initialItems)) }
    var cursor by remember { mutableStateOf(initialCursor) }
    var more by remember { mutableStateOf(initialMore) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val seen = remember { mutableSetOf<String?>() }
    val footer: @Composable () -> Unit = {
        LaunchedEffect(cursor, attempt) {
            withContext(Dispatchers.IO) { request(cursor) }.fold({ page ->
                seen.add(cursor)
                val updatedItems = pages.append(page.items)
                val nextMore = page.nextCursor != null && page.nextCursor !in seen
                items = updatedItems
                more = nextMore
                cursor = page.nextCursor
                onStateChanged?.invoke(updatedItems, page.nextCursor, nextMore)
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
        when {
            error != null -> Column(
                Modifier.fillMaxWidth().padding(vertical = TvSpace.LG),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
            ) {
                Text(
                    text = error.orEmpty(),
                    color = glass.secondary,
                    fontSize = TvType.Body,
                    lineHeight = TvType.BodyLine,
                )
                GlassButton(
                    onClick = { error = null; attempt++ },
                    modifier = Modifier.contentEdges(first = items.isEmpty(), last = true),
                    emphasis = ButtonEmphasis.PRIMARY,
                ) {
                    Text("重新加载", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                }
            }
            items.isEmpty() -> TrackListSkeleton(rows = 5)
            else -> Box(
                Modifier.fillMaxWidth().padding(vertical = TvSpace.MD),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "正在加载更多…",
                    color = glass.secondary,
                    fontSize = TvType.Body,
                    lineHeight = TvType.BodyLine,
                )
            }
        }
    }
    val pendingCursor = cursor.takeIf { more && items.isNotEmpty() }
    body(items, pendingCursor, if (more) footer else null)
}

@Composable
internal fun CollectionGrid(
    cards: List<ContentCard>,
    open: (ContentCard) -> Unit,
    footer: (@Composable () -> Unit)?,
    emptyMessage: String = "这里还没有收藏",
    gridState: LazyGridState = rememberLazyGridState(),
    restoreCardId: String? = null,
    onRestoreConsumed: () -> Unit = {},
) {
    if (cards.isEmpty() && footer == null) {
        TvStatePanel(
            iconRes = R.drawable.ic_music_note,
            title = emptyMessage,
            message = "去发现页浏览更多推荐，或尝试切换其他分类",
        )
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(144.dp),
        state = gridState,
        modifier = Modifier.fillMaxSize().fadingListEdges(),
        contentPadding = browsePadding(),
        horizontalArrangement = Arrangement.spacedBy(TvSpace.MD),
        verticalArrangement = Arrangement.spacedBy(TvSpace.MD),
    ) {
        itemsIndexed(cards, key = { _, c -> c.id }, contentType = { _, c -> c.kind }) { i, card ->
            val restoreModifier = if (restoreCardId == card.id) {
                val target = remember { FocusRequester() }
                LaunchedEffect(restoreCardId) {
                    withFrameNanos { }
                    if (target.requestFocus()) onRestoreConsumed()
                }
                Modifier.focusRequester(target)
            } else {
                Modifier
            }
            MediaPosterCard(
                title = card.title,
                imageUrl = card.artworkUrl,
                subtitle = when (card.kind) {
                    ContentKind.ARTIST -> card.subtitle.ifBlank { "歌手" }
                    ContentKind.ALBUM -> card.subtitle.ifBlank { "专辑" }
                    else -> null
                },
                circularArtwork = card.kind == ContentKind.ARTIST,
                onClick = { open(card) },
                modifier = Modifier
                    .fillMaxWidth()
                    .contentEdges(first = i == 0)
                    .then(restoreModifier),
            )
        }
        if (footer != null) item(span = { GridItemSpan(maxLineSpan) }) { footer() }
    }
}

@Composable
internal fun CollectionDetail(
    repo: TvContentRepository,
    kind: ContentKind,
    id: String,
    title: String,
    artworkUrl: String = "",
    onPlayAll: ((List<Track>, TrackPageContinuation?) -> Unit)? = null,
    play: (Track, List<Track>, TrackPageContinuation?) -> Unit,
) = key(kind, id) {
    // Cards use typed route ids; repository endpoints take the underlying KuGou id.
    val rawId = id.removePrefix("${kind.name.lowercase()}:")
    val headerDetail by produceState<ContentDetail?>(null, kind, rawId) {
        if (kind != ContentKind.PLAYLIST || !rawId.startsWith("library_")) {
            value = withContext(Dispatchers.IO) { repo.detail(kind, rawId) }.getOrNull()
        }
    }
    val loadPage: suspend (String?) -> Result<PagedResult<Track>> = { cursor ->
        when (kind) {
            ContentKind.ARTIST -> repo.artistTracks(rawId, cursor)
            ContentKind.ALBUM -> repo.albumTracks(rawId, cursor)
            ContentKind.PLAYLIST -> repo.playlistTracks(rawId, cursor)
            else -> error("Unsupported collection kind: $kind")
        }
    }
    PagedContentWithCursor(
        load = loadPage,
        id = Track::id,
    ) { tracks, nextCursor, footer ->
        val continuation = nextCursor?.let { TrackPageContinuation(it, loadPage) }
        SongList(
            title = if (kind == ContentKind.ALBUM) {
                headerDetail?.title?.takeIf(String::isNotBlank) ?: title.ifBlank { "专辑" }
            } else title,
            tracks = tracks,
            footer = footer,
            onPlayAll = if (onPlayAll != null && tracks.isNotEmpty()) ({ onPlayAll(tracks, continuation) }) else null,
            hasMore = nextCursor != null,
            headerDetail = headerDetail,
            artworkUrl = artworkUrl,
            focusPlayAllFirst = false,
            play = { selected, list -> play(selected, list, continuation) },
        )
    }
}

private data class LibraryTileSpec(
    val section: LibrarySection,
    val title: String,
    val subtitle: String,
    val iconRes: Int,
)

private val primaryLibraryTiles = listOf(
    LibraryTileSpec(
        section = LibrarySection.FAVORITE_SONGS,
        title = "红心收藏",
        subtitle = "我喜欢的全部歌曲",
        iconRes = R.drawable.ic_heart_filled,
    ),
    LibraryTileSpec(
        section = LibrarySection.HISTORY,
        title = "最近播放",
        subtitle = "随时继续上次的旋律",
        iconRes = R.drawable.ic_history,
    ),
)

private val secondaryLibraryTiles = listOf(
    LibraryTileSpec(
        section = LibrarySection.CREATED_PLAYLISTS,
        title = "自建歌单",
        subtitle = "亲手整理的个人曲单",
        iconRes = R.drawable.ic_playlist,
    ),
    LibraryTileSpec(
        section = LibrarySection.FAVORITE_PLAYLISTS,
        title = "收藏歌单",
        subtitle = "收藏的精选歌单",
        iconRes = R.drawable.ic_folder_heart,
    ),
    LibraryTileSpec(
        section = LibrarySection.FAVORITE_ALBUMS,
        title = "收藏专辑",
        subtitle = "珍藏的完整音乐作品",
        iconRes = R.drawable.ic_album,
    ),
)

private val cloudLibraryTile = LibraryTileSpec(
    section = LibrarySection.CLOUD,
    title = "酷狗云盘",
    subtitle = "播放酷狗账号上传的歌曲",
    iconRes = R.drawable.ic_cloud,
)

private val sections = (primaryLibraryTiles + secondaryLibraryTiles + cloudLibraryTile).map { it.section to it.title }

internal data class CachedGridSection(
    val cards: List<ContentCard>,
    val cursor: String?,
    val more: Boolean,
)

@Composable
internal fun LibraryScreen(
    model: NativeMusicViewModel,
    account: KugouAccount?,
    login: () -> Unit,
    browseRevision: Long,
) {
    val focus = LocalShellFocus.current
    var section by rememberSaveable { mutableStateOf<LibrarySection?>(null) }
    var webDavOpen by rememberSaveable { mutableStateOf(false) }
    var collection by rememberSaveable { mutableStateOf<String?>(null) }
    var collectionTitle by rememberSaveable { mutableStateOf("") }
    var collectionArtwork by rememberSaveable { mutableStateOf("") }
    var originCardId by rememberSaveable { mutableStateOf("") }
    var returningToGrid by rememberSaveable { mutableStateOf(false) }
    val gridHolder = rememberSaveableStateHolder()
    val cachedGrids = remember(account?.userId, browseRevision) {
        mutableStateMapOf<LibrarySection, CachedGridSection>()
    }
    var returningToSection by remember { mutableStateOf<LibrarySection?>(null) }
    var returningToWebDav by remember { mutableStateOf(false) }
    val active = section
    val title = sections.find { it.first == active }?.second.orEmpty()
    val liked by model.favoriteKeys.collectAsStateWithLifecycle()
    val additions by model.favoriteAdditions.collectAsStateWithLifecycle()

    BackHandler(enabled = active != null && !webDavOpen) {
        if (collection != null) {
            returningToGrid = true
            collection = null
        } else {
            returningToSection = active
            section = null
        }
    }

    val sectionList = rememberLazyListState()
    if (webDavOpen) {
        WebDavScreen(
            model = model,
            onExitToLibrary = {
                returningToWebDav = true
                webDavOpen = false
            },
        )
    } else if (active == null) {
        val openSection: (LibrarySection) -> Unit = { dest ->
            if (account == null) login()
            else {
                focus?.pendingEntry = true
                section = dest
            }
        }

        val returnAnchor = remember { FocusRequester() }
        val webDavReturnAnchor = remember { FocusRequester() }
        LaunchedEffect(returningToSection, returningToWebDav) {
            if (returningToSection == null && !returningToWebDav) return@LaunchedEffect
            withFrameNanos { }
            if (returningToWebDav) {
                runCatching { webDavReturnAnchor.requestFocus() }
                returningToWebDav = false
            } else {
                runCatching { returnAnchor.requestFocus() }
                returningToSection = null
            }
        }
        fun Modifier.restore(spec: LibraryTileSpec) =
            if (returningToSection == spec.section) focusRequester(returnAnchor) else this
        LazyColumn(
            state = sectionList,
            modifier = Modifier.fillMaxSize().fadingListEdges(),
            contentPadding = browsePadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Text(
                    text = "我的音乐",
                    color = glass.ink,
                    fontSize = TvType.PageTitle,
                    lineHeight = TvType.PageTitleLine,
                    fontWeight = FontWeight.Bold,
                )
            }

            // 账号卡：首焦入口，按 Up 回到顶部导航
            item {
                GlassAction(
                    onClick = login,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 78.dp)
                        .contentEdges(first = true, entry = true),
                    size = FocusSize.ROW,
                    surfaceStyle = SurfaceStyle.RAISED,
                    shapeOverride = largeShape,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = TvSpace.LG, vertical = TvSpace.SM),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (account?.avatarUrl != null) {
                            AsyncArtwork(account.avatarUrl, Modifier.size(48.dp).clip(CircleShape))
                        } else {
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .background(glass.surfaceFocused, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_nav_user),
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp),
                                    tint = glass.ink,
                                )
                            }
                        }
                        Spacer(Modifier.width(TvSpace.MD))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = account?.nickname ?: "登录酷狗账号",
                                color = glass.ink,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (account == null) {
                                    "扫码登录解锁完整曲库与收藏"
                                } else if (account.membership == "none") {
                                    "已连接酷狗账号"
                                } else {
                                    "酷狗 ${account.membership.uppercase()} 会员"
                                },
                                color = glass.secondary,
                                fontSize = TvType.Body,
                                lineHeight = TvType.BodyLine,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            Modifier
                                .background(
                                    if (account == null) glass.accent else glass.surfaceFocused,
                                    pillShape,
                                )
                                .padding(horizontal = TvSpace.MD, vertical = TvSpace.XS),
                        ) {
                            Text(
                                text = if (account == null) "扫码登录" else "管理账号",
                                color = if (account == null) glass.onAccent else glass.ink,
                                fontSize = TvType.Body,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            // 2+3 均衡大卡片网格：第 1 行 2 张高频大卡
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TvSpace.MD),
                ) {
                    primaryLibraryTiles.forEach { spec ->
                        LibraryEntryCard(
                            spec = spec,
                            modifier = Modifier.weight(1f).restore(spec).heightIn(min = 104.dp),
                            onClick = { openSection(spec.section) },
                        )
                    }
                }
            }

            // 第 2 行 3 张歌单与专辑卡
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TvSpace.MD),
                ) {
                    secondaryLibraryTiles.forEach { spec ->
                        LibraryEntryCard(
                            spec = spec,
                            modifier = Modifier.weight(1f).restore(spec).heightIn(min = 96.dp),
                            onClick = { openSection(spec.section) },
                        )
                    }
                }
            }

            // 第 3 行：酷狗云盘 + 自定义网盘（WebDAV 无需登录酷狗即可使用）
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TvSpace.MD),
                ) {
                    LibraryEntryCard(
                        spec = cloudLibraryTile,
                        modifier = Modifier
                            .weight(1f)
                            .restore(cloudLibraryTile)
                            .heightIn(min = 96.dp)
                            .contentEdges(last = true)
                            .testTag("library-entry-kugou-cloud"),
                        onClick = { openSection(LibrarySection.CLOUD) },
                    )
                    CustomDriveEntryCard(
                        modifier = Modifier
                            .weight(1f)
                            .then(if (returningToWebDav) Modifier.focusRequester(webDavReturnAnchor) else Modifier)
                            .heightIn(min = 96.dp)
                            .contentEdges(last = true)
                            .testTag("library-entry-webdav"),
                        onClick = {
                            focus?.pendingEntry = true
                            webDavOpen = true
                        },
                    )
                }
            }
        }
    } else if (collection != null) {
        CollectionDetail(
            repo = model.content,
            kind = if (active == LibrarySection.FAVORITE_ALBUMS) ContentKind.ALBUM else ContentKind.PLAYLIST,
            id = collection!!,
            title = collectionTitle,
            artworkUrl = collectionArtwork,
            onPlayAll = { queueTracks, continuation -> model.playAll(queueTracks, continuation) },
            play = { track, queueTracks, continuation -> model.play(track, queueTracks, continuation) },
        )
    } else key(active) {
        val snapshot = cachedGrids[active]
        PagedContentWithCursor(
            load = { model.content.librarySection(active, it) },
            id = ContentCard::id,
            initialItems = snapshot?.cards.orEmpty(),
            initialCursor = snapshot?.cursor,
            initialMore = snapshot?.more ?: true,
            onStateChanged = { items, nextCursor, hasMore ->
                if (active != LibrarySection.HISTORY && active != LibrarySection.FAVORITE_SONGS && active != LibrarySection.CLOUD) {
                    cachedGrids[active] = CachedGridSection(items, nextCursor, hasMore)
                }
            },
        ) { cards, nextCursor, footer ->
            if (active == LibrarySection.HISTORY || active == LibrarySection.FAVORITE_SONGS || active == LibrarySection.CLOUD) {
                val tracks = remember(cards, liked, additions, active) {
                    val page = cards.mapNotNull { card ->
                        model.boundTrack(card.id)
                            ?: if (active == LibrarySection.CLOUD) model.boundTrack(card.id.removePrefix("cloud:")) else null
                    }
                    when (active) {
                        LibrarySection.FAVORITE_SONGS -> (additions + page)
                            .filter { liked?.contains(it.favoriteKey()) != false }
                            .distinctBy { it.favoriteKey() }
                        else -> page
                    }
                }
                val continuation = nextCursor?.let { cursorValue ->
                    TrackPageContinuation(cursorValue) { pageCursor ->
                        model.content.librarySection(active, pageCursor).map { cardPage ->
                            val resolvedTracks = cardPage.items.mapNotNull { card ->
                                model.boundTrack(card.id)
                                    ?: if (active == LibrarySection.CLOUD) model.boundTrack(card.id.removePrefix("cloud:")) else null
                            }
                            val filteredTracks = if (active == LibrarySection.FAVORITE_SONGS) {
                                resolvedTracks.filter { liked?.contains(it.favoriteKey()) != false }
                            } else {
                                resolvedTracks
                            }
                            PagedResult(
                                items = filteredTracks,
                                nextCursor = cardPage.nextCursor,
                                total = cardPage.total,
                                librarySync = cardPage.librarySync,
                            )
                        }
                    }
                }
                if (active == LibrarySection.CLOUD && tracks.isEmpty() && footer == null) {
                    TvStatePanel(
                        iconRes = R.drawable.ic_cloud,
                        title = "酷狗云盘暂无歌曲",
                        message = "在手机酷狗 App 上传个人歌曲后，即可在这里直接播放",
                    )
                } else {
                    SongList(
                        title = title,
                        tracks = tracks,
                        footer = footer,
                        onPlayAll = if (tracks.isNotEmpty()) ({ model.playAll(tracks, continuation) }) else null,
                        hasMore = nextCursor != null,
                        focusPlayAllFirst = false,
                        play = { track, queueTracks -> model.play(track, queueTracks, continuation) },
                    )
                }
            } else {
                gridHolder.SaveableStateProvider("grid-${active.name}") {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.padding(horizontal = TvSpace.SM)) { DetailTitle(title) }
                        CollectionGrid(
                            cards = cards,
                            open = { card ->
                                originCardId = card.id
                                returningToGrid = false
                                collection = card.detailId ?: card.id
                                collectionTitle = card.title
                                collectionArtwork = card.artworkUrl
                                focus?.pendingEntry = true
                            },
                            footer = footer,
                            restoreCardId = originCardId.takeIf { returningToGrid && it.isNotBlank() },
                            onRestoreConsumed = { returningToGrid = false },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryEntryCard(
    spec: LibraryTileSpec,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tint = when (spec.section) {
        LibrarySection.FAVORITE_SONGS -> glass.accent
        LibrarySection.HISTORY -> if (glass.dark) Color(0xFF86D5D0) else Color(0xFF116664)
        LibrarySection.CLOUD -> if (glass.dark) Color(0xFF8AB4F8) else Color(0xFF1A56B0)
        else -> glass.ink
    }
    val colors = glass
    val primary = spec in primaryLibraryTiles
    val primaryGradient = if (primary) {
        remember(tint, colors.dark) {
            Brush.horizontalGradient(
                listOf(tint.copy(alpha = if (colors.dark) 0.20f else 0.13f), tint.copy(alpha = 0f)),
            )
        }
    } else null
    GlassAction(
        onClick = onClick,
        modifier = modifier,
        size = FocusSize.CARD,
        surfaceStyle = SurfaceStyle.QUIET,
        shapeOverride = largeShape,
    ) {
        if (primaryGradient != null) {
            Spacer(Modifier.matchParentSize().background(primaryGradient))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = TvSpace.LG, vertical = TvSpace.MD),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TvSpace.MD),
        ) {
            Box(
                Modifier.size(if (primary) 52.dp else 44.dp)
                    .background(tint.copy(alpha = if (primary) 0.15f else 0.08f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(spec.iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = tint,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = spec.title,
                    color = glass.ink,
                    fontSize = if (primary) TvType.SectionTitle else 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = spec.subtitle,
                    color = glass.secondary,
                    fontSize = TvType.Body,
                    lineHeight = TvType.BodyLine,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CustomDriveEntryCard(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tint = if (glass.dark) Color(0xFFB39DDB) else Color(0xFF513885)
    GlassAction(
        onClick = onClick,
        modifier = modifier,
        size = FocusSize.CARD,
        surfaceStyle = SurfaceStyle.QUIET,
        shapeOverride = largeShape,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = TvSpace.LG, vertical = TvSpace.MD),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TvSpace.MD),
        ) {
            Box(
                Modifier.size(44.dp).background(tint.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_nas_drive),
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = tint,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "自定义网盘",
                    color = glass.ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "WebDAV / NAS / AList 免登录播放",
                    color = glass.secondary,
                    fontSize = TvType.Body,
                    lineHeight = TvType.BodyLine,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
