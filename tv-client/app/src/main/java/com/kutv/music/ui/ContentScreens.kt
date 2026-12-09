package com.kutv.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.core.model.AlbumDetail
import com.kutv.music.core.model.ArtistDetail
import com.kutv.music.core.model.ContentDetail
import com.kutv.music.core.model.PlaylistDetail
import com.kutv.music.core.model.Track
import com.kutv.music.ui.components.TrackRow
import com.kutv.music.ui.components.TvStatePanel
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.launch

@Composable
internal fun SongList(
    title: String,
    tracks: List<Track>,
    footer: (@Composable () -> Unit)? = null,
    onPlayAll: (() -> Unit)? = null,
    hasMore: Boolean = false,
    focusPlayAllFirst: Boolean = true,
    headerDetail: ContentDetail? = null,
    play: (Track, List<Track>) -> Unit,
) {
    if (tracks.isEmpty() && footer == null) {
        Column(Modifier.fillMaxSize()) {
            DetailTitle(title)
            EmptyContent("暂无歌曲")
        }
        return
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = LocalShellFocus.current
    DisposableEffect(focus, listState) {
        val enter: () -> Unit = {
            if (listState.firstVisibleItemIndex == 0 && focus?.firstContent?.requestFocus() == true) {
                focus.pendingEntry = false
            } else {
                focus?.pendingEntry = true
                val revision = focus?.entryRevision
                scope.launch {
                    listState.scrollToItem(0)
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
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth().fadingListEdges(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = browsePadding(),
        verticalArrangement = Arrangement.spacedBy(TvSpace.XS),
    ) {
        // 页头始终占单个 item，保证定位索引（如 DailySelectionTest 第 30 项）稳定
        item {
            Column(Modifier.fillMaxWidth()) {
                if (headerDetail != null) {
                    DetailHeroBanner(headerDetail)
                }
                when {
                    onPlayAll == null -> DetailTitle(title)
                    focusPlayAllFirst -> DailySelectionHeader(title, tracks.size, onPlayAll)
                    else -> CollectionListHeader(title, tracks.size, hasMore, onPlayAll)
                }
            }
        }
        itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
            val isFirstRow = index == 0
            TrackRow(
                index = index,
                track = track,
                onClick = { play(track, tracks) },
                modifier = Modifier.contentEdges(
                    first = isFirstRow && onPlayAll == null,
                    entry = isFirstRow && (onPlayAll == null || !focusPlayAllFirst),
                    last = index == tracks.lastIndex && footer == null,
                ),
            )
        }
        if (footer != null) item { footer() }
    }
}

@Composable
private fun DailySelectionHeader(title: String, count: Int, playAll: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = TvSpace.XS, vertical = TvSpace.SM),
        horizontalArrangement = Arrangement.spacedBy(TvSpace.LG),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TvSpace.XXS)) {
            Text(
                text = title,
                color = glass.ink,
                fontSize = TvType.HeroTitle,
                lineHeight = TvType.HeroTitleLine,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "今天为你挑选的 $count 首歌，每日更新。",
                color = glass.secondary,
                fontSize = 15.sp,
                lineHeight = 20.sp,
            )
        }
        GlassButton(
            onClick = playAll,
            modifier = Modifier.contentEdges(first = true).testTag("daily-play-all"),
            emphasis = ButtonEmphasis.PRIMARY,
        ) {
            Icon(painterResource(R.drawable.ic_play), null, Modifier.size(16.dp), tint = glass.onAccent)
            Spacer(Modifier.width(TvSpace.XS))
            Text("播放全部", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun CollectionListHeader(title: String, count: Int, hasMore: Boolean, playAll: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = TvSpace.XS, vertical = TvSpace.SM),
        horizontalArrangement = Arrangement.spacedBy(TvSpace.LG),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TvSpace.XXS)) {
            Text(
                text = title,
                color = glass.ink,
                fontSize = TvType.PageTitle,
                lineHeight = TvType.PageTitleLine,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
            ) {
                Text(
                    text = if (hasMore) "已加载 $count 首，播放时自动加载全部" else "共 $count 首歌曲",
                    color = glass.secondary,
                    fontSize = TvType.Body,
                    lineHeight = TvType.BodyLine,
                    style = TvType.TabularStyle,
                )
            }
        }
        GlassButton(
            onClick = playAll,
            modifier = Modifier.contentEdges(first = true, entry = false),
            emphasis = ButtonEmphasis.PRIMARY,
        ) {
            Icon(painterResource(R.drawable.ic_play), null, Modifier.size(16.dp), tint = glass.onAccent)
            Spacer(Modifier.width(TvSpace.XS))
            Text("播放全部", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun DetailHeroBanner(detail: ContentDetail) {
    val (metaLine, introLine, circular) = when (detail) {
        is ArtistDetail -> Triple("歌手精选", detail.summary, true)
        is AlbumDetail -> Triple(
            listOf(detail.artist, detail.publishDate).filter(String::isNotBlank).joinToString(" · "),
            detail.introduction,
            false,
        )
        is PlaylistDetail -> Triple(
            detail.creator?.nickname?.takeIf(String::isNotBlank)?.let { "创建者：$it" }.orEmpty(),
            detail.introduction,
            false,
        )
        else -> Triple("", "", false)
    }
    if (detail.artworkUrl.isBlank() && metaLine.isBlank() && introLine.isBlank()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = TvSpace.XS, vertical = TvSpace.XS)
            .background(glass.surfaceQuiet, RoundedCornerShape(TvRadius.LG))
            .padding(TvSpace.MD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TvSpace.MD),
    ) {
        if (detail.artworkUrl.isNotBlank()) {
            AsyncArtwork(
                url = detail.artworkUrl,
                modifier = Modifier
                    .size(72.dp)
                    .clip(if (circular) CircleShape else RoundedCornerShape(TvRadius.MD)),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TvSpace.XXS)) {
            if (metaLine.isNotBlank()) {
                Text(
                    text = metaLine,
                    color = glass.accent,
                    fontSize = TvType.Body,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (introLine.isNotBlank()) {
                Text(
                    text = introLine,
                    color = glass.secondary,
                    fontSize = TvType.Body,
                    lineHeight = TvType.BodyLine,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun DetailTitle(title: String) {
    Text(
        text = title,
        modifier = Modifier.fillMaxWidth().padding(horizontal = TvSpace.XS, vertical = TvSpace.XS),
        color = glass.ink,
        fontSize = TvType.PageTitle,
        lineHeight = TvType.PageTitleLine,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun EmptyContent(label: String) {
    TvStatePanel(
        iconRes = R.drawable.ic_music_note,
        title = label,
        message = "这里暂时还没有内容，去其他栏目看看吧",
    )
}

internal fun browsePadding() = PaddingValues(
    start = TvSpace.SM,
    end = TvSpace.SM,
    top = TvSpace.XS,
    bottom = TvDesignTokens.LIST_BOTTOM_DP.dp,
)
