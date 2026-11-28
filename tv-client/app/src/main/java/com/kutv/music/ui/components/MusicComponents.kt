package com.kutv.music.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import com.kutv.music.R
import com.kutv.music.ui.ActionIcon
import com.kutv.music.ui.LocalSongActions
import com.kutv.music.ui.displayTitle
import com.kutv.music.ui.favoriteKey
import com.kutv.music.ui.clockTime
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Glow
import com.kutv.music.core.model.Capability
import com.kutv.music.core.model.Track
import com.kutv.music.ui.AsyncArtwork
import com.kutv.music.ui.theme.*

@Composable
fun PageHeading(
    eyebrow: String,
    title: String,
    subtitle: String,
) {
    Column {
        Text(eyebrow, color = glass.secondary, fontSize = 13.sp, letterSpacing = 2.6.sp)
        Text(title, color = glass.ink, fontSize = 36.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = glass.secondary, fontSize = 16.sp)
    }
}

@Composable
fun HeroMusicCard(track: Track, onClick: () -> Unit, modifier: Modifier = Modifier, eyebrow: String = "为你精选") {
    GlassAction(onClick, modifier.height(141.dp).testTag("hero-${track.id}"), size = FocusSize.CARD) {
        Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(117.dp).clip(RoundedCornerShape(15.dp)).background(glass.bottom)) {
                AsyncArtwork(track.artworkUri, Modifier.fillMaxSize())
            }
            Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(eyebrow, color = glass.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(track.displayTitle(), color = glass.ink, fontSize = 26.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artists.joinToString(" · "), color = glass.secondary, fontSize = 15.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun MusicArtworkCard(track: Track, onClick: () -> Unit, modifier: Modifier = Modifier, badge: String? = null) {
    GlassAction(onClick, modifier.width(152.dp), size = FocusSize.CARD) {
        Column(Modifier.padding(8.dp)) {
            Box(Modifier.fillMaxWidth().height(102.dp).clip(RoundedCornerShape(15.dp)).background(glass.bottom)) {
                AsyncArtwork(track.artworkUri, Modifier.fillMaxSize())
                badge?.let { PreviewBadge(Modifier.padding(6.dp), it) }
            }
            Spacer(Modifier.height(7.dp))
            Text(track.displayTitle(), color = glass.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artists.joinToString(" · "), color = glass.secondary, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun TrackRow(index: Int, track: Track, onClick: () -> Unit, modifier: Modifier = Modifier, inlineActions: Boolean = true) {
    val actions = LocalSongActions.current.takeIf { inlineActions }
    val main = remember(track.id) { FocusRequester() }
    val first = remember(track.id) { FocusRequester() }
    val manager = LocalFocusManager.current
    var active by remember(track.id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().onFocusChanged { active = it.hasFocus }.focusGroup(),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        GlassAction(onClick, modifier.weight(1f).focusRequester(main).focusProperties {
            if (active && actions != null) right = first
        }.testTag("track-${track.id}"), selected = active, size = FocusSize.ROW) {
            Row(Modifier.fillMaxWidth().height(63.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text((index + 1).toString().padStart(2, '0'), color = glass.secondary, fontSize = 13.sp)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.size(39.dp).clip(RoundedCornerShape(9.dp)).background(glass.bottom)) {
                    AsyncArtwork(track.artworkUri, Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.displayTitle(), color = glass.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artists.joinToString(" · "), color = glass.secondary, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(12.dp))
                Text(if (track.durationMs > 0) clockTime(track.durationMs) else "—", color = glass.secondary, fontSize = 13.sp)
            }
        }
        if (active && actions != null) {
            val videoId by produceState(track.mvId, track.id) {
                if (value == null) {
                    kotlinx.coroutines.delay(650)
                    value = actions.findVideo(track)
                }
            }
            val fade = remember { Animatable(0f) }
            LaunchedEffect(Unit) { fade.animateTo(1f, tween(130)) }
            Row(Modifier.graphicsLayer { alpha = fade.value; translationX = (1f - fade.value) * 7.dp.toPx() }.onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (it.key == Key.DirectionLeft) { main.requestFocus(); return@onPreviewKeyEvent true }
                val dir = when (it.key) {
                    Key.DirectionUp -> FocusDirection.Up
                    Key.DirectionDown -> FocusDirection.Down
                    else -> return@onPreviewKeyEvent false
                }
                main.requestFocus()
                manager.moveFocus(dir)
                true
            }, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val liked = track.favoriteKey() in actions.favorites
                ActionIcon(if (liked) "取消收藏" else "收藏", R.drawable.ic_heart,
                    Modifier.focusRequester(first).focusProperties { left = main }.testTag("favorite-${track.id}"), liked) { actions.favorite(track) }
                if (videoId != null) ActionIcon("播放 MV", R.drawable.ic_mv) { actions.mv(track.copy(mvId = videoId)) }
                ActionIcon("下一首播放", R.drawable.ic_enqueue) { actions.enqueue(track) }
            }
        }
    }
}

@Composable
fun PreviewBadge(modifier: Modifier = Modifier, text: String = "功能预览") {
    Box(
        modifier = modifier.background(Color(0xFFE5A33F), RoundedCornerShape(20.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color(0xFF211609), fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun CapabilityLabel(capability: Capability) {
    if (capability == Capability.PREVIEW) PreviewBadge()
}

@Composable
fun StatePanel(title: String, message: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = glass.ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Text(message, color = glass.secondary, fontSize = 15.sp)
        }
    }
}
