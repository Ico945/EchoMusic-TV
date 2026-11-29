package com.kutv.music.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.tv.material3.Icon
import com.kutv.music.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.kutv.music.core.model.Track
import com.kutv.music.ui.components.TrackRow
import com.kutv.music.ui.theme.*

@Composable
internal fun SongList(title: String, tracks: List<Track>, footer: (@Composable () -> Unit)? = null,
    onPlayAll: (() -> Unit)? = null, play: (Track, List<Track>) -> Unit) {
    if (tracks.isEmpty() && footer == null) {
        Column { DetailTitle(title); EmptyContent("暂无歌曲") }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxWidth().fadingListEdges(), horizontalAlignment = Alignment.CenterHorizontally, contentPadding = browsePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            if (onPlayAll == null) DetailTitle(title)
            else DailySelectionHeader(title, tracks.size, onPlayAll)
        }
        itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
            Box(Modifier.fillMaxWidth(.94f)) {
                TrackRow(index, track, { play(track, tracks) },
                    Modifier.contentEdges(first = index == 0 && onPlayAll == null, last = index == tracks.lastIndex && footer == null))
            }
        }
        if (footer != null) item { footer() }
    }
}

@Composable
private fun DailySelectionHeader(title: String, count: Int, playAll: () -> Unit) {
    Row(Modifier.fillMaxWidth(.94f).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = glass.ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("今天为你挑选的 $count 首歌，每日更新。", color = glass.secondary, fontSize = 15.sp)
        }
        GlassButton(playAll, Modifier.contentEdges(first = true).testTag("daily-play-all"), selected = true) {
            Icon(painterResource(R.drawable.ic_play), null, Modifier.size(18.dp), tint = glass.accent)
            Spacer(Modifier.width(7.dp))
            Text("播放全部", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun DetailTitle(title: String) {
    Text(title, Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        color = glass.ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
}

@Composable
internal fun EmptyContent(label: String) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(54.dp).glassSurface(pillShape), contentAlignment = Alignment.Center) {
            androidx.tv.material3.Icon(androidx.compose.ui.res.painterResource(com.kutv.music.R.drawable.ic_queue),
                null, Modifier.size(25.dp), tint = glass.secondary)
        }
        Spacer(Modifier.height(12.dp))
        Text(label, color = glass.secondary, fontSize = 18.sp)
    }
}

internal fun browsePadding() = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = TvDesignTokens.LIST_BOTTOM_DP.dp)
