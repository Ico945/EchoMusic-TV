package com.kutv.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.core.model.ContentCard
import com.kutv.music.core.model.ContentKind
import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.SearchCategory
import com.kutv.music.core.model.Track
import com.kutv.music.data.TvContentRepository
import com.kutv.music.ui.components.TvBannerToast
import com.kutv.music.ui.components.TvStatePanel
import com.kutv.music.ui.theme.*
import com.kutv.music.webdav.WebDavMediaTypes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ArtistLink(val name: String, val id: String?)

internal fun Track.artistLinks(): List<ArtistLink> {
    val drive = source as? PlaybackSource.WebDav
    // A drive's fallback artist is the user's server label. Only use an explicit file credit.
    val fileCredit = drive?.remotePath?.substringAfterLast('/')?.substringBefore(" - ", "")?.trim()
    return artists.map(String::trim)
        .filterNot { WebDavMediaTypes.isDrivePlaceholderArtist(it, "") || it.equals("unknown artist", true) }
        .filter { drive == null || it == fileCredit }
        .distinctBy { it.lowercase() }
        .map { ArtistLink(it, artistIds[it]) }
}

internal fun List<ContentCard>.uniqueArtistNamed(name: String): ContentCard? =
    singleOrNull { it.kind == ContentKind.ARTIST && it.title.trim().equals(name.trim(), ignoreCase = true) }

@Composable
internal fun ArtistByline(names: String, album: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        GlassAction(
            onClick = onClick,
            modifier = modifier.weight(1f, fill = false).heightIn(min = 28.dp).testTag("player-artist"),
            surfaceStyle = SurfaceStyle.NONE,
            shapeOverride = pillShape,
        ) {
            Row(
                Modifier.padding(start = TvSpace.SM, end = TvSpace.XXS),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    names, modifier = Modifier.weight(1f, fill = false).basicMarquee(iterations = 2),
                    color = glass.accent, fontSize = TvType.Title, fontWeight = FontWeight.Medium,
                    lineHeight = TvType.TitleLine, maxLines = 1,
                )
                Icon(painterResource(R.drawable.ic_back), "查看歌手",
                    Modifier.size(16.dp).rotate(180f), tint = glass.accent)
            }
        }
        if (album.isNotBlank()) {
            Text(
                album, modifier = Modifier.widthIn(max = 148.dp).padding(start = TvSpace.XXS),
                color = glass.secondary, fontSize = TvType.Title, lineHeight = TvType.TitleLine,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ArtistChooser(artists: List<ArtistLink>, lastSelected: Int, select: (Int) -> Unit) {
    val initial = remember { FocusRequester() }
    var entering by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.58f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 400.dp).fillMaxWidth().heightIn(max = 410.dp)
                .background(glass.solid, heroShape).border(1.dp, glass.edge, heroShape).padding(TvSpace.LG),
            verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
        ) {
            Text("选择歌手", fontSize = TvType.PageTitle, color = glass.ink, fontWeight = FontWeight.Bold)
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false),
                state = rememberLazyListState(initialFirstVisibleItemIndex = lastSelected),
                contentPadding = PaddingValues(TvSpace.XS),
                verticalArrangement = Arrangement.spacedBy(TvSpace.XS),
            ) {
                itemsIndexed(artists, key = { _, artist -> artist.name }) { index, artist ->
                    if (entering && index == lastSelected) LaunchedEffect(initial) {
                        if (initial.requestFocus()) entering = false
                    }
                    GlassAction(
                        onClick = { select(index) },
                        modifier = Modifier.fillMaxWidth()
                            .then(if (index == lastSelected) Modifier.focusRequester(initial) else Modifier),
                        size = FocusSize.ROW,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = TvSpace.MD, vertical = TvSpace.SM),
                            horizontalArrangement = Arrangement.spacedBy(TvSpace.MD),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(36.dp).background(glass.accentSoft, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.ic_nav_user), null, Modifier.size(19.dp), tint = glass.accent)
                            }
                            Text(artist.name, Modifier.weight(1f), color = glass.ink, fontSize = TvType.Title,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(painterResource(R.drawable.ic_back), null, Modifier.size(18.dp).rotate(180f), tint = glass.secondary)
                        }
                    }
                }
            }
            Text("按返回键回到播放页", color = glass.secondary, fontSize = TvType.Body)
        }
    }
}

/** Own a separate focus scope so backing out restores the player and its original source page. */
@Composable
internal fun PlayerArtistScreen(
    artists: List<ArtistLink>,
    repo: TvContentRepository,
    onPlay: (Track, List<Track>, TrackPageContinuation?) -> Unit,
    onPlayAll: (List<Track>, TrackPageContinuation?) -> Unit,
    toast: ToastNotice?,
    close: () -> Unit,
) {
    var chosen by remember(artists) { mutableStateOf(artists.singleOrNull()) }
    var picked by remember(chosen) { mutableStateOf<ContentCard?>(null) }
    var restoreMatch by remember(chosen) { mutableStateOf<String?>(null) }
    val matchGrid = key(chosen) { rememberLazyGridState() }
    var lastSinger by remember(artists) { mutableIntStateOf(0) }
    var attempt by remember(chosen) { mutableIntStateOf(0) }
    val credit = chosen
    val matches = if (credit != null && credit.id == null) key(credit, attempt) {
        produceState<Result<List<ContentCard>>?>(null, repo) {
            value = withContext(Dispatchers.IO) {
                repo.search(credit.name, SearchCategory.ARTIST, null).map { it.items }
            }
        }.value
    } else null
    val target = picked ?: credit?.let { link ->
        if (link.id != null) ContentCard("artist:${link.id}", link.name, ContentKind.ARTIST)
        else matches?.getOrNull()?.uniqueArtistNamed(link.name)
    }
    val back: () -> Unit = {
        when {
            picked != null -> {
                restoreMatch = picked?.id
                picked = null
            }
            credit != null && artists.size > 1 -> chosen = null
            else -> close()
        }
    }
    val backLabel = when {
        picked != null -> "返回搜索结果"
        credit != null && artists.size > 1 -> "返回歌手列表"
        else -> "返回播放"
    }
    FullscreenLayer(back) {
        if (credit == null) {
            ArtistChooser(artists, lastSinger) { index ->
                lastSinger = index
                chosen = artists[index]
            }
            return@FullscreenLayer
        }
        val focus = remember(credit, target?.id, attempt) {
            ShellFocus().apply { pendingEntry = restoreMatch == null }
        }
        CompositionLocalProvider(LocalShellFocus provides focus) {
            Box(Modifier.fillMaxSize().testTag("player-artist-screen")) {
                AmbientBackground(glass.ambient)
                Column(Modifier.fillMaxSize().padding(horizontal = TvSpace.XXL, vertical = TvSpace.LG)) {
                    GlassButton(
                        onClick = back,
                        modifier = Modifier.focusRequester(focus.upTarget),
                        emphasis = ButtonEmphasis.QUIET,
                    ) {
                        Icon(painterResource(R.drawable.ic_back), null, Modifier.size(17.dp), tint = glass.ink)
                        Text(backLabel, fontSize = TvType.Title, color = glass.ink)
                    }
                    Spacer(Modifier.height(TvSpace.SM))
                    LaunchedEffect(focus) {
                        if (focus.pendingEntry) focus.upTarget.requestFocus()
                    }
                    when {
                        target != null -> CollectionDetail(
                            repo = repo,
                            kind = ContentKind.ARTIST,
                            id = target.id,
                            title = target.title,
                            artworkUrl = target.artworkUrl,
                            onPlayAll = onPlayAll,
                            play = onPlay,
                        )
                        matches == null -> DetailTitle("正在查找「${credit.name}」…")
                        matches.isFailure || matches.getOrNull().isNullOrEmpty() -> TvStatePanel(
                            iconRes = R.drawable.ic_nav_user,
                            title = if (matches.isFailure) "歌手信息暂时无法加载" else "未找到「${credit.name}」",
                            message = "可以重试或返回播放页",
                            actionLabel = "重新查找",
                            onAction = { attempt++ },
                            actionModifier = Modifier.contentEdges(first = true),
                        )
                        else -> {
                            DetailTitle("与「${credit.name}」相关的歌手")
                            CollectionGrid(
                                cards = matches.getOrThrow(),
                                open = { picked = it },
                                footer = null,
                                gridState = matchGrid,
                                restoreCardId = restoreMatch,
                                onRestoreConsumed = { restoreMatch = null },
                            )
                        }
                    }
                }
                TvBannerToast(toast?.text, toast?.isError == true, Modifier.align(Alignment.TopCenter))
            }
        }
    }
}
