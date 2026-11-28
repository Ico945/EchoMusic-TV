package com.kutv.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.core.model.Track
import com.kutv.music.ui.theme.*

@Composable
internal fun MiniPlayer(track: Track, isPlaying: Boolean, positionMs: Long, durationMs: Long,
    onTogglePlay: () -> Unit, onPrevious: () -> Unit, onNext: () -> Unit, onOpenPlayer: () -> Unit,
    focus: ShellFocus, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(.86f).widthIn(max = 900.dp).height(60.dp)
        .glassSurface(pillShape, selected = true).onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionUp) {
                if (!focus.enterContent()) focus.top()
                true
            } else false
        }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassAction(onOpenPlayer, Modifier.weight(1f).height(46.dp).focusRequester(focus.mini)
            .testTag("mini-player"), material = false) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(glassShape).background(glass.top)) {
                    AsyncArtwork(track.artworkUri, Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.displayTitle(), color = glass.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artists.joinToString(" · "), color = glass.secondary, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(16.dp))
                Box(Modifier.weight(.72f).height(3.dp).background(glass.ink.copy(alpha = .17f), pillShape)) {
                    val fraction = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(glass.accent, pillShape))
                }
                Spacer(Modifier.width(10.dp))
            }
        }
        TransportIcon("上一首", R.drawable.ic_prev, onPrevious)
        TransportIcon(if (isPlaying) "暂停" else "播放", if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play, onTogglePlay)
        TransportIcon("下一首", R.drawable.ic_next, onNext)
    }
}

@Composable
private fun TransportIcon(label: String, icon: Int, action: () -> Unit) {
    GlassAction(action, Modifier.size(36.dp)) {
        Icon(painterResource(icon), label, Modifier.size(17.dp), tint = glass.ink)
    }
}
