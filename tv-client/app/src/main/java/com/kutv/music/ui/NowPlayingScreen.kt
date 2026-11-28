package com.kutv.music.ui

import android.view.KeyEvent as RemoteKey
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.application.playback.PlayerSnapshot
import com.kutv.music.core.model.*
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.delay

@Composable
internal fun FullscreenLayer(back: () -> Unit, body: @Composable () -> Unit) {
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false,
        dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        val window = (androidx.compose.ui.platform.LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setDimAmount(0f)
            window?.let {
                androidx.core.view.WindowCompat.getInsetsController(it, it.decorView).apply {
                    systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                }
            }
        }
        CompositionLocalProvider(LocalShellFocus provides null) { body() }
    }
}

@Composable
internal fun NowPlayingScreen(player: PlayerSnapshot, track: Track, seek: (Long) -> Unit,
    toggle: () -> Unit, previous: () -> Unit, next: () -> Unit, mode: () -> Unit,
    select: (Track) -> Unit, media: (RemoteKey) -> Boolean, suspended: Boolean, close: () -> Unit) {
    val actions = LocalSongActions.current
    var hidden by remember { mutableStateOf(false) }
    var epoch by remember { mutableIntStateOf(0) }
    var queue by remember { mutableStateOf(false) }
    val play = remember { FocusRequester() }
    val sleep = remember { FocusRequester() }
    val listButton = remember { FocusRequester() }
    val slider = remember { FocusRequester() }
    val buttons = remember { List(5) { FocusRequester() } }
    var last by remember { mutableStateOf(play) }
    var restoreTarget by remember { mutableStateOf(play) }
    var swallowed by remember { mutableIntStateOf(-1) }
    fun wake() { hidden = false; epoch++ }
    LaunchedEffect(epoch, player.isPlaying, queue, suspended) {
        if (player.isPlaying && !queue && !suspended) { delay(10_000); restoreTarget = last; hidden = true }
    }
    val back = { when { hidden -> wake(); queue -> { queue = false; restoreTarget = listButton }; else -> close() } }
    FullscreenLayer(back) {
        LaunchedEffect(hidden, queue, suspended) {
            if (!suspended && !queue) { withFrameNanos { }; if (hidden) sleep.requestFocus() else if (!runCatching { restoreTarget.requestFocus() }.getOrDefault(false)) play.requestFocus() }
        }
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            val native = e.nativeKeyEvent
            if (native.keyCode == swallowed) {
                if (native.action == RemoteKey.ACTION_UP) swallowed = -1
                return@onPreviewKeyEvent true
            }
            if (native.action == RemoteKey.ACTION_DOWN) {
                if (hidden) { swallowed = native.keyCode; wake(); return@onPreviewKeyEvent true }
                epoch++
            }
            media(native)
        }) {
            AmbientBackground(albumPalette(track.artworkUri))
            Row(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(42.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.size(minOf(maxWidth, maxHeight, 274.dp)).clip(glassShape).background(glass.top)) {
                            AsyncArtwork(track.artworkUri, Modifier.fillMaxSize())
                        }
                    }
                    Text(track.displayTitle(), color = glass.ink, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artists.joinToString(" · "), color = glass.secondary, fontSize = 16.sp, maxLines = 1)
                    val opacity = animateFloatAsState(if (hidden) 0f else 1f, tween(240), label = "player-controls")
                    Column(Modifier.fillMaxWidth().graphicsLayer { alpha = opacity.value }.focusProperties {
                        canFocus = !hidden
                    }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!hidden || opacity.value > 0f) {
                            fun Modifier.anchor(r: FocusRequester) = focusRequester(r).onFocusChanged { if (it.isFocused) last = r }
                            GlassAction(toggle, Modifier.fillMaxWidth().height(38.dp).anchor(slider).testTag("player-seek").onPreviewKeyEvent {
                                if (it.type != KeyEventType.KeyDown) false else when (it.key) {
                                    Key.DirectionLeft -> { seek(-10000); true }; Key.DirectionRight -> { seek(10000); true }; else -> false
                                }
                            }) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(clockTime(player.positionMs), color = glass.secondary, fontSize = 12.sp)
                                    Box(Modifier.weight(1f).height(3.dp).background(glass.top, pillShape)) {
                                        Box(Modifier.fillMaxHeight().fillMaxWidth((player.positionMs.toFloat() /
                                            player.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f)).background(glass.accent, pillShape))
                                    }
                                    Text(clockTime(player.durationMs), color = glass.secondary, fontSize = 12.sp)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                ActionIcon("上一首", R.drawable.ic_prev, Modifier.anchor(buttons[0]), onClick = previous)
                                ActionIcon(if (player.isPlaying) "暂停" else "播放", if (player.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                                    Modifier.anchor(play).testTag("player-play"), onClick = toggle)
                                ActionIcon("下一首", R.drawable.ic_next, Modifier.anchor(buttons[1]), onClick = next)
                                ActionIcon(listOf("顺序播放","单曲循环","列表循环").getOrElse(player.repeatMode) { "顺序播放" },
                                    R.drawable.ic_repeat, Modifier.anchor(buttons[2]), player.repeatMode != 0, mode)
                                if (actions != null) {
                                    val liked = track.favoriteKey() in actions.favorites
                                    ActionIcon(if (liked) "取消收藏" else "收藏", R.drawable.ic_heart, Modifier.anchor(buttons[3]), liked) { restoreTarget = last; actions.favorite(track) }
                                    if (!track.mvId.isNullOrBlank()) ActionIcon("切换 MV", R.drawable.ic_mv, Modifier.anchor(buttons[4])) { restoreTarget = last; actions.mv(track) }
                                }
                                ActionIcon("播放队列", R.drawable.ic_queue, Modifier.anchor(listButton)) { queue = !queue }
                            }
                        } else Spacer(Modifier.height(82.dp))
                    }
                    Spacer(Modifier.height(10.dp))
                }
                Box(Modifier.weight(1.12f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                    if (queue) {
                        val entry = remember { FocusRequester() }
                        val state = rememberLazyListState(initialFirstVisibleItemIndex = player.queueIndex.coerceAtLeast(0))
                        LazyColumn(state = state, modifier = Modifier.fillMaxSize().fadingListEdges(), contentPadding = browsePadding()) {
                            itemsIndexed(player.queue) { index, t ->
                                val current = index == player.queueIndex.coerceAtLeast(0)
                                if (current) LaunchedEffect(Unit) { entry.requestFocus() }
                                com.kutv.music.ui.components.TrackRow(index, t, { select(t); queue = false; restoreTarget = listButton },
                                    if (current) Modifier.focusRequester(entry) else Modifier, inlineActions = false)
                            }
                        }
                    } else LyricPane(player.lyrics, player.positionMs)
                }
            }
            if (hidden) Box(Modifier.fillMaxSize().focusRequester(sleep).testTag("player-asleep").focusable())
        }
    }
}

@Composable
private fun LyricPane(lines: List<TimedLyricLine>, position: Long) {
    BoxWithConstraints(Modifier.fillMaxSize().testTag("player-lyrics"), contentAlignment = Alignment.CenterStart) {
        if (lines.isEmpty()) Text("暂无同步歌词", color = glass.secondary, fontSize = 23.sp)
        else {
            val current = activeLyricIndex(lines, position).coerceAtLeast(0)
            val state = rememberLazyListState()
            val lineHeight = 72.dp
            LaunchedEffect(current, lines) { state.animateScrollToItem(current) }
            LazyColumn(Modifier.fillMaxSize().fadingListEdges().focusProperties { canFocus = false },
                state = state, userScrollEnabled = false,
                contentPadding = PaddingValues(vertical = ((maxHeight - lineHeight) / 2).coerceAtLeast(0.dp))) {
                itemsIndexed(lines) { index, line ->
                    val distance = kotlin.math.abs(index - current)
                    Box(Modifier.height(lineHeight), contentAlignment = Alignment.CenterStart) {
                        Text(line.text, color = if (distance == 0) glass.ink else glass.ink.copy(alpha = if (distance == 1) .65f else .40f),
                            fontSize = if (distance == 0) 27.sp else 21.sp, lineHeight = 31.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (distance == 0) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}
