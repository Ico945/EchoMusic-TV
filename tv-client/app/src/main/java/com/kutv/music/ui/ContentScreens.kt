package com.kutv.music.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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

// Leave roughly one adjacent track visible before the next D-pad step.
private val songListScroll = TvKeepInViewSpec(marginFraction = 0.18f)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SongList(
    title: String,
    tracks: List<Track>,
    footer: (@Composable () -> Unit)? = null,
    onPlayAll: (() -> Unit)? = null,
    hasMore: Boolean = false,
    focusPlayAllFirst: Boolean = true,
    headerDetail: ContentDetail? = null,
    artworkUrl: String = "",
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
    CompositionLocalProvider(LocalBringIntoViewSpec provides songListScroll) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().fadingListEdges(),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = browsePadding(),
            verticalArrangement = Arrangement.spacedBy(TvSpace.XS),
        ) {
            // 页头始终占单个 item，保证定位索引（如 DailySelectionTest 第 30 项）稳定
            item(contentType = "header") {
                when {
                    onPlayAll == null -> DetailTitle(title)
                    focusPlayAllFirst -> DailySelectionHeader(title, tracks.size, onPlayAll)
                    else -> CollectionListHeader(
                        title = title,
                        count = tracks.size,
                        hasMore = hasMore,
                        headerDetail = headerDetail,
                        artworkUrl = artworkUrl,
                        playAll = onPlayAll,
                    )
                }
            }
            itemsIndexed(tracks, key = { _, track -> track.id }, contentType = { _, _ -> "track" }) { index, track ->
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
            if (footer != null) item(contentType = "footer") { footer() }
        }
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
private fun CollectionListHeader(
    title: String,
    count: Int,
    hasMore: Boolean,
    headerDetail: ContentDetail?,
    artworkUrl: String,
    playAll: () -> Unit,
) {
    val resolvedArt = artworkUrl.ifBlank { headerDetail?.artworkUrl.orEmpty() }
    val subtitleMeta = when (headerDetail) {
        is ArtistDetail -> headerDetail.summary
        is AlbumDetail -> listOf(headerDetail.artist, headerDetail.publishDate)
            .filter(String::isNotBlank)
            .joinToString(" · ")
        is PlaylistDetail -> headerDetail.creator?.nickname?.takeIf(String::isNotBlank)
            ?.let { "创建者：$it" }
            ?: headerDetail.introduction
        else -> ""
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = TvSpace.XS, vertical = TvSpace.SM),
        horizontalArrangement = Arrangement.spacedBy(TvSpace.LG),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (resolvedArt.isNotBlank()) {
            val artShape = if (headerDetail is ArtistDetail) CircleShape else glassShape
            Box(
                Modifier
                    .size(56.dp)
                    .clip(artShape)
                    .background(glass.surfaceRaised),
            ) {
                AsyncArtwork(resolvedArt, Modifier.fillMaxSize())
            }
        }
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
            val countText = if (hasMore) "已加载 $count 首，播放时自动加载全部" else "共 $count 首歌曲"
            val summaryText = if (subtitleMeta.isNotBlank()) "$countText · $subtitleMeta" else countText
            Text(
                text = summaryText,
                color = glass.secondary,
                fontSize = TvType.Body,
                lineHeight = TvType.BodyLine,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TvType.TabularStyle,
            )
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

private val defaultBrowsePadding = PaddingValues(
    start = TvSpace.SM,
    end = TvSpace.SM,
    top = TvSpace.XS,
    bottom = TvDesignTokens.LIST_BOTTOM_DP.dp,
)

internal fun browsePadding() = defaultBrowsePadding
