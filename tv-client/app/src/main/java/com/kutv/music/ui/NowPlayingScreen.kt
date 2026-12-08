package com.kutv.music.ui

import android.view.KeyEvent as RemoteKey
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.application.playback.PlayerSnapshot
import com.kutv.music.core.model.*
import com.kutv.music.ui.components.TrackRow
import com.kutv.music.ui.components.TvBannerToast
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.delay

@Composable
internal fun FullscreenLayer(
    back: () -> Unit,
    keepScreenOn: Boolean = false,
    body: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = back,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = androidx.compose.ui.platform.LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        DisposableEffect(view, window, keepScreenOn) {
            val previousKeepScreenOn = view.keepScreenOn
            if (keepScreenOn) {
                view.keepScreenOn = true
                window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onDispose {
                if (keepScreenOn) {
                    view.keepScreenOn = previousKeepScreenOn
                    window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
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
internal fun NowPlayingScreen(
    player: PlayerSnapshot,
    track: Track,
    seek: (Long) -> Unit,
    toggle: () -> Unit,
    previous: () -> Unit,
    next: () -> Unit,
    mode: () -> Unit,
    select: (Track) -> Unit,
    media: (RemoteKey) -> Boolean,
    suspended: Boolean,
    close: () -> Unit,
    externalToast: ToastNotice? = null,
    fallbackArtworkUri: String? = null,
) {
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

    // 全屏 Dialog 内的独立轻提示状态（递增 id 防竞态），并合并外部透传提示
    var localToast by remember { mutableStateOf<ToastNotice?>(null) }
    var localToastSeq by remember { mutableLongStateOf(0L) }
    var repeatTriggeredByUser by remember { mutableStateOf(false) }

    fun showPlayerToast(text: String) {
        localToastSeq++
        localToast = ToastNotice(id = localToastSeq, text = text, isError = false)
    }

    LaunchedEffect(localToast?.id) {
        if (localToast != null) {
            delay(TvMotion.BannerMs)
            localToast = null
        }
    }
    val activeToast = localToast ?: externalToast

    LaunchedEffect(player.repeatMode) {
        if (repeatTriggeredByUser) {
            repeatTriggeredByUser = false
            val label = when (player.repeatMode) {
                1 -> "单曲循环"
                2 -> "列表循环"
                else -> "顺序播放"
            }
            showPlayerToast("播放模式：$label")
        }
    }

    fun wake() {
        hidden = false
        epoch++
    }

    LaunchedEffect(epoch, player.isPlaying, queue, suspended) {
        if (player.isPlaying && !queue && !suspended) {
            delay(10_000)
            restoreTarget = last
            hidden = true
        }
    }

    val back = {
        when {
            hidden -> wake()
            queue -> {
                queue = false
                restoreTarget = listButton
            }
            else -> close()
        }
    }

    FullscreenLayer(back, keepScreenOn = true) {
        LaunchedEffect(hidden, queue, suspended) {
            if (!suspended && !queue) {
                withFrameNanos { }
                if (hidden) {
                    sleep.requestFocus()
                } else if (!runCatching { restoreTarget.requestFocus() }.getOrDefault(false)) {
                    play.requestFocus()
                }
            }
        }
        Box(
            Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                val native = e.nativeKeyEvent
                if (native.keyCode == swallowed) {
                    if (native.action == RemoteKey.ACTION_UP) swallowed = -1
                    return@onPreviewKeyEvent true
                }
                if (native.action == RemoteKey.ACTION_DOWN) {
                    if (hidden) {
                        swallowed = native.keyCode
                        wake()
                        return@onPreviewKeyEvent true
                    }
                    if (native.repeatCount == 0 && native.keyCode in setOf(
                            RemoteKey.KEYCODE_MENU,
                            RemoteKey.KEYCODE_INFO,
                            RemoteKey.KEYCODE_CAPTIONS,
                        )
                    ) {
                        swallowed = native.keyCode
                        back()
                        return@onPreviewKeyEvent true
                    }
                    epoch++
                }
                media(native)
            }
        ) {
            val effectiveArtwork = track.artworkUri.ifBlank { fallbackArtworkUri.orEmpty() }
            AmbientBackground(albumPalette(effectiveArtwork))

            Row(
                Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = TvSpace.LG),
                horizontalArrangement = Arrangement.spacedBy(42.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 左侧唱片舞台与播控区
                val immersion by animateFloatAsState(
                    targetValue = if (hidden) 1f else 0f,
                    animationSpec = tween(380, easing = FastOutSlowInEasing),
                    label = "player-immersion",
                )
                val density = androidx.compose.ui.platform.LocalDensity.current
                val stageShiftPx = with(density) { (77.dp * immersion).toPx() }
                val controlsShiftPx = with(density) { (18.dp * immersion).toPx() }

                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
                ) {
                    val coverScale by animateFloatAsState(
                        targetValue = if (player.isPlaying) 1f else 0.95f,
                        animationSpec = tween(220, easing = FastOutSlowInEasing),
                        label = "cover-scale",
                    )
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .graphicsLayer {
                                translationY = stageShiftPx
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
                    ) {
                        BoxWithConstraints(
                            Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            val totalCoverScale = coverScale * (1f + 0.06f * immersion)
                            Box(
                                Modifier
                                    .size(minOf(maxWidth, maxHeight, 266.dp))
                                    .graphicsLayer {
                                        scaleX = totalCoverScale
                                        scaleY = totalCoverScale
                                    }
                                    .clip(heroShape)
                                    .background(glass.surfaceRaised)
                            ) {
                                AsyncArtwork(
                                    url = track.artworkUri,
                                    modifier = Modifier.fillMaxSize(),
                                    fallbackUrl = fallbackArtworkUri,
                                )
                            }
                        }

                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = TvSpace.SM),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(TvSpace.XXS),
                        ) {
                            Text(
                                text = track.displayTitle(),
                                color = glass.ink,
                                fontSize = 25.sp,
                                lineHeight = 31.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val subtitleMeta = remember(track.artists, track.album) {
                                listOf(track.artists.joinToString(" · "), track.album)
                                    .filter(String::isNotBlank)
                                    .joinToString(" · ")
                            }
                            Text(
                                text = subtitleMeta,
                                color = glass.secondary,
                                fontSize = TvType.Title,
                                lineHeight = TvType.TitleLine,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    val opacity by animateFloatAsState(
                        targetValue = if (hidden) 0f else 1f,
                        animationSpec = tween(220),
                        label = "player-controls",
                    )
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                alpha = opacity
                                translationY = controlsShiftPx
                            }
                            .focusProperties { canFocus = !hidden },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
                    ) {
                        if (!hidden || opacity > 0f) {
                            fun Modifier.anchor(r: FocusRequester) =
                                focusRequester(r).onFocusChanged { if (it.isFocused) last = r }

                            var seekFocused by remember { mutableStateOf(false) }
                            val trackHeight by animateDpAsState(
                                targetValue = if (seekFocused) 6.dp else 3.dp,
                                animationSpec = tween(TvMotion.FocusMs),
                                label = "seek-height",
                            )
                            val progress = (player.positionMs.toFloat() / player.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f)

                            // 进度条：未聚焦时极简去壳，聚焦时显示轨道加粗与滑块圆点（零冗余交互）
                            GlassAction(
                                onClick = toggle,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(38.dp)
                                    .anchor(slider)
                                    .onFocusChanged { seekFocused = it.isFocused }
                                    .testTag("player-seek")
                                    .onPreviewKeyEvent {
                                        if (it.type != KeyEventType.KeyDown) false
                                        else when (it.key) {
                                            Key.DirectionLeft -> {
                                                seek(-10_000)
                                                true
                                            }
                                            Key.DirectionRight -> {
                                                seek(10_000)
                                                true
                                            }
                                            else -> false
                                        }
                                    },
                                surfaceStyle = SurfaceStyle.NONE,
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = TvSpace.MD),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(TvSpace.SM),
                                ) {
                                    Text(
                                        text = clockTime(player.positionMs),
                                        color = if (seekFocused) glass.ink else glass.secondary,
                                        fontSize = TvType.NumericMeta,
                                        style = TvType.TabularStyle,
                                    )
                                    Box(
                                        Modifier.weight(1f).height(14.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(trackHeight)
                                                .background(glass.hairline, pillShape)
                                        )
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (progress > 0f) {
                                                Box(
                                                    Modifier
                                                        .weight(progress)
                                                        .height(trackHeight)
                                                        .background(
                                                            if (seekFocused) glass.ink else glass.accent,
                                                            pillShape,
                                                        )
                                                )
                                            }
                                            if (seekFocused) {
                                                Box(
                                                    Modifier
                                                        .size(12.dp)
                                                        .background(glass.pureControlBg, CircleShape)
                                                )
                                            }
                                            val rest = (1f - progress).coerceAtLeast(0.0001f)
                                            Spacer(Modifier.weight(rest))
                                        }
                                    }
                                    Text(
                                        text = clockTime(player.durationMs),
                                        color = if (seekFocused) glass.ink else glass.secondary,
                                        fontSize = TvType.NumericMeta,
                                        style = TvType.TabularStyle,
                                    )
                                }
                            }

                            // 上排居中主播控：[ 上一首 — 纯白高亮播放/暂停 — 下一首 ]
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(TvSpace.LG),
                            ) {
                                ActionIcon(
                                    label = "上一首",
                                    icon = R.drawable.ic_prev,
                                    modifier = Modifier.size(42.dp).anchor(buttons[0]),
                                    surfaceStyle = SurfaceStyle.NONE,
                                    onClick = previous,
                                )
                                GlassAction(
                                    onClick = toggle,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .anchor(play)
                                        .testTag("player-play"),
                                    surfaceStyle = SurfaceStyle.PURE_LIGHT,
                                ) {
                                    Icon(
                                        painter = painterResource(
                                            if (player.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                                        ),
                                        contentDescription = if (player.isPlaying) "暂停" else "播放",
                                        modifier = Modifier.size(23.dp),
                                        tint = glass.pureControlInk,
                                    )
                                }
                                ActionIcon(
                                    label = "下一首",
                                    icon = R.drawable.ic_next,
                                    modifier = Modifier.size(42.dp).anchor(buttons[1]),
                                    surfaceStyle = SurfaceStyle.NONE,
                                    onClick = next,
                                )
                            }

                            // 下排居中轻量化次级控制：[ 循环 / 收藏 / MV / 队列 ]
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                ActionIcon(
                                    label = listOf("顺序播放", "单曲循环", "列表循环")
                                        .getOrElse(player.repeatMode) { "顺序播放" },
                                    icon = if (player.repeatMode == 1) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                                    modifier = Modifier.size(36.dp).anchor(buttons[2]),
                                    selected = player.repeatMode != 0,
                                    surfaceStyle = if (player.repeatMode != 0) SurfaceStyle.RAISED else SurfaceStyle.NONE,
                                ) {
                                    repeatTriggeredByUser = true
                                    mode()
                                }
                                if (actions != null) {
                                    val liked = track.favoriteKey() in actions.favorites
                                    ActionIcon(
                                        label = if (liked) "取消收藏" else "收藏",
                                        icon = if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart,
                                        modifier = Modifier.size(36.dp).anchor(buttons[3]),
                                        selected = liked,
                                        surfaceStyle = if (liked) SurfaceStyle.RAISED else SurfaceStyle.NONE,
                                    ) {
                                        restoreTarget = last
                                        actions.favorite(track)
                                    }
                                    if (!track.mvId.isNullOrBlank()) {
                                        ActionIcon(
                                            label = "切换 MV",
                                            icon = R.drawable.ic_mv,
                                            modifier = Modifier.size(36.dp).anchor(buttons[4]),
                                            surfaceStyle = SurfaceStyle.NONE,
                                        ) {
                                            restoreTarget = last
                                            actions.mv(track)
                                        }
                                    }
                                }
                                ActionIcon(
                                    label = "播放队列",
                                    icon = R.drawable.ic_queue,
                                    modifier = Modifier.size(36.dp).anchor(listButton),
                                    selected = queue,
                                    surfaceStyle = if (queue) SurfaceStyle.RAISED else SurfaceStyle.NONE,
                                ) { queue = !queue }
                            }
                        } else {
                            Spacer(Modifier.height(154.dp))
                        }
                    }
                }

                // 右侧歌词 / 播放队列舞台
                Box(Modifier.weight(1.12f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                    if (queue) {
                        val entry = remember { FocusRequester() }
                        val state = rememberLazyListState(initialFirstVisibleItemIndex = player.queueIndex.coerceAtLeast(0))
                        Column(Modifier.fillMaxSize()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = TvSpace.SM, vertical = TvSpace.SM),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "播放队列",
                                    color = glass.ink,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = if (player.queue.isNotEmpty()) {
                                        "第 ${(player.queueIndex + 1).coerceIn(1, player.queue.size)} / ${player.queue.size} 首"
                                    } else {
                                        "共 0 首"
                                    },
                                    color = glass.secondary,
                                    fontSize = TvType.Body,
                                    style = TvType.TabularStyle,
                                )
                            }
                            LazyColumn(
                                state = state,
                                modifier = Modifier.fillMaxSize().fadingListEdges(),
                                contentPadding = browsePadding(),
                                verticalArrangement = Arrangement.spacedBy(TvSpace.XS),
                            ) {
                                itemsIndexed(player.queue, key = { index, t -> "${t.id}-$index" }) { index, t ->
                                    val current = index == player.queueIndex.coerceAtLeast(0)
                                    if (current) LaunchedEffect(Unit) {
                                        withFrameNanos { }
                                        entry.requestFocus()
                                    }
                                    TrackRow(
                                        index = index,
                                        track = t,
                                        onClick = {
                                            select(t)
                                            queue = false
                                            restoreTarget = listButton
                                        },
                                        modifier = if (current) Modifier.focusRequester(entry) else Modifier,
                                        inlineActions = false,
                                        isCurrent = current,
                                        isPlaying = current && player.isPlaying,
                                    )
                                }
                            }
                        }
                    } else {
                        LyricPane(player.lyrics, player.positionMs)
                    }
                }
            }

            if (hidden) {
                Box(Modifier.fillMaxSize().focusRequester(sleep).testTag("player-asleep").focusable())
            }

            // 挂载于全屏 Dialog 最上层，确保循环模式/收藏/全局报错轻提示稳定可见
            TvBannerToast(
                message = activeToast?.text,
                isError = activeToast?.isError == true,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}

@Composable
private fun LyricPane(lines: List<TimedLyricLine>, position: Long) {
    BoxWithConstraints(
        Modifier.fillMaxSize().testTag("player-lyrics"),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (lines.isEmpty()) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_music_note),
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = glass.tertiary,
                )
                Text(
                    text = "暂无同步歌词",
                    color = glass.secondary,
                    fontSize = TvType.SectionTitle,
                    fontWeight = FontWeight.Medium,
                )
            }
        } else {
            val current = activeLyricIndex(lines, position).coerceAtLeast(0)
            val state = rememberLazyListState()
            val lineHeight = (72f * LocalFontScale.current.factor).dp
            var lastLinesRef by remember { mutableStateOf<List<TimedLyricLine>?>(null) }
            LaunchedEffect(current, lines) {
                if (lastLinesRef !== lines) {
                    lastLinesRef = lines
                    state.scrollToItem(current)
                } else {
                    state.animateScrollToItem(current)
                }
            }
            LazyColumn(
                Modifier.fillMaxSize().fadingListEdges().focusProperties { canFocus = false },
                state = state,
                userScrollEnabled = false,
                contentPadding = PaddingValues(vertical = ((maxHeight - lineHeight) / 2).coerceAtLeast(0.dp)),
            ) {
                itemsIndexed(lines) { index, line ->
                    val distance = kotlin.math.abs(index - current)
                    val targetScale = when (distance) {
                        0 -> 1.0f
                        1 -> 0.86f
                        else -> 0.78f
                    }
                    val targetAlpha = if (glass.dark) {
                        when (distance) {
                            0 -> 1.0f
                            1 -> 0.56f
                            else -> 0.28f
                        }
                    } else {
                        when (distance) {
                            0 -> 1.0f
                            1 -> 0.74f
                            else -> 0.48f
                        }
                    }
                    val scale by animateFloatAsState(
                        targetValue = targetScale,
                        animationSpec = tween(TvMotion.LyricMs, easing = FastOutSlowInEasing),
                        label = "lyric-scale",
                    )
                    val alpha by animateFloatAsState(
                        targetValue = targetAlpha,
                        animationSpec = tween(TvMotion.LyricMs, easing = FastOutSlowInEasing),
                        label = "lyric-alpha",
                    )
                    // 固定排版字号与行高，仅用 GPU graphicsLayer 驱动缩放与透明，杜绝换行重排掉帧
                    Box(Modifier.height(lineHeight).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        Text(
                            text = line.text,
                            color = glass.ink,
                            fontSize = 24.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                this.alpha = alpha
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            },
                        )
                    }
                }
            }
        }
    }
}
