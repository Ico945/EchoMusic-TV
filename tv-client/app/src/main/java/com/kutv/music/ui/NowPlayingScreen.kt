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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.application.playback.PlayerSnapshot
import com.kutv.music.core.model.*
import com.kutv.music.player.MusicSleepTimerRuntime
import com.kutv.music.ui.components.TrackRow
import com.kutv.music.ui.components.TvBannerToast
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal enum class ImmersiveKeyDisposition {
    WAKE_AND_CONSUME,
    MEDIA_AND_WAKE,
    EXIT_IMMEDIATELY,
    PASS_THROUGH,
}

internal fun classifyImmersiveKey(keyCode: Int): ImmersiveKeyDisposition = when (keyCode) {
    RemoteKey.KEYCODE_DPAD_UP,
    RemoteKey.KEYCODE_DPAD_DOWN,
    RemoteKey.KEYCODE_DPAD_LEFT,
    RemoteKey.KEYCODE_DPAD_RIGHT,
    RemoteKey.KEYCODE_DPAD_CENTER,
    RemoteKey.KEYCODE_ENTER,
    RemoteKey.KEYCODE_NUMPAD_ENTER -> ImmersiveKeyDisposition.WAKE_AND_CONSUME
    RemoteKey.KEYCODE_MEDIA_PLAY_PAUSE,
    RemoteKey.KEYCODE_MEDIA_PLAY,
    RemoteKey.KEYCODE_MEDIA_PAUSE,
    RemoteKey.KEYCODE_MEDIA_NEXT,
    RemoteKey.KEYCODE_MEDIA_PREVIOUS,
    RemoteKey.KEYCODE_MEDIA_FAST_FORWARD,
    RemoteKey.KEYCODE_MEDIA_REWIND -> ImmersiveKeyDisposition.MEDIA_AND_WAKE
    RemoteKey.KEYCODE_MENU,
    RemoteKey.KEYCODE_INFO,
    RemoteKey.KEYCODE_CAPTIONS -> ImmersiveKeyDisposition.EXIT_IMMEDIATELY
    else -> ImmersiveKeyDisposition.PASS_THROUGH
}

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
    positionFlow: StateFlow<Long>? = null,
    seekTo: (String, Long) -> Unit = { _, pos -> seek(pos - player.positionMs) },
    switchQuality: suspend (String) -> Boolean = { false },
    shuffleQueue: () -> Unit = {},
    removeQueueItem: (Track) -> Unit = {},
    clearPendingQueue: () -> Unit = {},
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
                        return@onPreviewKeyEvent when (classifyImmersiveKey(native.keyCode)) {
                            ImmersiveKeyDisposition.WAKE_AND_CONSUME -> {
                                swallowed = native.keyCode
                                wake()
                                true
                            }
                            ImmersiveKeyDisposition.MEDIA_AND_WAKE -> {
                                if (native.repeatCount == 0) wake()
                                media(native)
                            }
                            ImmersiveKeyDisposition.EXIT_IMMEDIATELY -> {
                                if (native.repeatCount == 0) {
                                    swallowed = native.keyCode
                                    back()
                                }
                                true
                            }
                            ImmersiveKeyDisposition.PASS_THROUGH -> false
                        }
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

            val lyricFocusRequester = remember { FocusRequester() }
            val canBrowseLyrics = !queue && player.lyrics.isNotEmpty()

            var burnInStep by remember { mutableIntStateOf(0) }
            LaunchedEffect(hidden) {
                if (!hidden) {
                    burnInStep = 0
                } else {
                    while (true) {
                        delay(60_000L)
                        burnInStep = (burnInStep + 1) % 4
                    }
                }
            }
            val pixelShiftTargetX = when {
                !hidden || burnInStep == 0 -> 0.dp
                burnInStep == 1 -> (-3).dp
                burnInStep == 2 -> 3.dp
                else -> 2.dp
            }
            val pixelShiftTargetY = when {
                !hidden || burnInStep == 0 -> 0.dp
                burnInStep == 1 -> (-2).dp
                burnInStep == 2 -> 2.dp
                else -> (-3).dp
            }
            val pixelShiftX by animateDpAsState(pixelShiftTargetX, tween(2_000), label = "oled-shift-x")
            val pixelShiftY by animateDpAsState(pixelShiftTargetY, tween(2_000), label = "oled-shift-y")

            Row(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = pixelShiftX.toPx()
                        translationY = pixelShiftY.toPx()
                    }
                    .padding(horizontal = 40.dp, vertical = TvSpace.LG),
                horizontalArrangement = Arrangement.spacedBy(42.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 左侧唱片舞台与播控区（固定左右分栏比例，切歌与开关队列零横向跳动）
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
                            val qualityChoices = remember(track.qualities, player.quality) {
                                val available = track.qualities.filter(String::isNotBlank).distinct()
                                if (available.isNotEmpty()) available else listOf("128", "320", "flac")
                            }
                            val activeQuality = player.quality.ifBlank { qualityChoices.first() }
                            val activeQualityState by rememberUpdatedState(activeQuality)
                            val qualityScope = rememberCoroutineScope()
                            var qualityRequestSeq by remember(track.id) { mutableIntStateOf(0) }
                            var sleepMinutes by remember { mutableIntStateOf(0) }
                            LaunchedEffect(hidden) {
                                val activeTimer = MusicSleepTimerRuntime.timer
                                if (activeTimer != null && activeTimer.endsAt <= System.currentTimeMillis()) {
                                    sleepMinutes = 0
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
                            ) {
                                GlassAction(
                                    onClick = {
                                        if (qualityChoices.size <= 1) {
                                            showPlayerToast("当前歌曲仅支持 ${qualityLabel(activeQuality)}")
                                        } else {
                                            val idx = qualityChoices.indexOf(activeQuality)
                                            val nextQuality = qualityChoices[(idx + 1) % qualityChoices.size]
                                            val seq = ++qualityRequestSeq
                                            showPlayerToast("正在切换至 ${qualityLabel(nextQuality)}…")
                                            qualityScope.launch {
                                                val switched = switchQuality(nextQuality)
                                                if (seq != qualityRequestSeq) return@launch
                                                if (switched && !activeQualityState.equals(nextQuality, ignoreCase = true)) {
                                                    delay(220L)
                                                }
                                                if (seq != qualityRequestSeq) return@launch
                                                val actual = activeQualityState
                                                when {
                                                    actual.equals(nextQuality, ignoreCase = true) ->
                                                        showPlayerToast("已切换至 ${qualityLabel(actual)}")
                                                    !switched ->
                                                        showPlayerToast("音质切换失败，当前仍为 ${qualityLabel(actual)}")
                                                    else ->
                                                        showPlayerToast("该曲当前账号暂不支持 ${qualityLabel(nextQuality)}，已自动使用 ${qualityLabel(actual)}")
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 28.dp),
                                    surfaceStyle = SurfaceStyle.QUIET,
                                    shapeOverride = pillShape,
                                ) {
                                    Text(
                                        text = qualityLabel(activeQuality),
                                        color = glass.ink,
                                        fontSize = TvType.Body,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = TvSpace.SM, vertical = 2.dp),
                                    )
                                }
                                GlassAction(
                                    onClick = {
                                        val options = listOf(0, 15, 30, 60, 90)
                                        val nextMin = options[(options.indexOf(sleepMinutes) + 1) % options.size]
                                        val timer = MusicSleepTimerRuntime.timer
                                        if (timer != null) {
                                            timer.setMinutes(nextMin)
                                            sleepMinutes = nextMin
                                            showPlayerToast(
                                                if (nextMin == 0) "已关闭睡眠定时" else "将在 $nextMin 分钟后暂停播放",
                                            )
                                        } else {
                                            showPlayerToast("播放服务尚未就绪")
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 28.dp),
                                    selected = sleepMinutes > 0,
                                    surfaceStyle = if (sleepMinutes > 0) SurfaceStyle.RAISED else SurfaceStyle.QUIET,
                                    shapeOverride = pillShape,
                                ) {
                                    val timerEnds = MusicSleepTimerRuntime.timer?.endsAt ?: 0L
                                    val remainMin = ((timerEnds - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(1)
                                    Text(
                                        text = if (sleepMinutes > 0 && timerEnds > System.currentTimeMillis()) "定时 ${remainMin}分" else "定时",
                                        color = if (sleepMinutes > 0) glass.accent else glass.secondary,
                                        fontSize = TvType.Body,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = TvSpace.SM, vertical = 2.dp),
                                    )
                                }
                            }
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
                        fun Modifier.anchor(r: FocusRequester) =
                            focusRequester(r).onFocusChanged { if (it.isFocused) last = r }

                        SeekProgressBar(
                            trackId = track.id,
                            fallbackPositionMs = player.positionMs,
                            positionFlow = positionFlow,
                            durationMs = player.durationMs,
                            isPlaying = player.isPlaying,
                            buffering = player.buffering,
                            toggle = toggle,
                            seekTo = seekTo,
                            onInteraction = { epoch++ },
                            modifier = Modifier.anchor(slider),
                        )

                        // 上排居中主播控：[ 上一首 — 纯白高亮播放/暂停 — 下一首 ]
                        val playPulse = if (player.buffering) {
                            val transition = rememberInfiniteTransition(label = "play-buffer")
                            transition.animateFloat(
                                initialValue = 1f,
                                targetValue = 0.62f,
                                animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
                                label = "play-buffer-alpha",
                            ).value
                        } else 1f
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
                                    .graphicsLayer { alpha = playPulse }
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
                                modifier = Modifier
                                    .size(42.dp)
                                    .anchor(buttons[1])
                                    .focusProperties {
                                        if (canBrowseLyrics) right = lyricFocusRequester
                                    },
                                surfaceStyle = SurfaceStyle.NONE,
                                onClick = next,
                            )
                        }

                        // 下排居中固定槽位次级控制：[ 循环 / 收藏 / MV / 随机 / 队列 ]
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
                            val liked = actions != null && track.favoriteKey() in actions.favorites
                            ActionIcon(
                                label = if (liked) "取消收藏" else "收藏",
                                icon = if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart,
                                modifier = Modifier.size(36.dp).anchor(buttons[3]),
                                selected = liked,
                                surfaceStyle = if (liked) SurfaceStyle.RAISED else SurfaceStyle.NONE,
                            ) {
                                if (actions != null) {
                                    restoreTarget = last
                                    actions.favorite(track)
                                }
                            }
                            val hasMv = !track.mvId.isNullOrBlank()
                            ActionIcon(
                                label = if (hasMv) "切换 MV" else "暂无 MV",
                                icon = R.drawable.ic_mv,
                                modifier = Modifier
                                    .size(36.dp)
                                    .graphicsLayer { alpha = if (hasMv) 1f else 0.42f }
                                    .anchor(buttons[4]),
                                surfaceStyle = SurfaceStyle.NONE,
                            ) {
                                if (hasMv && actions != null) {
                                    restoreTarget = last
                                    actions.mv(track)
                                } else {
                                    showPlayerToast("当前歌曲暂无 MV")
                                }
                            }
                            GlassAction(
                                onClick = {
                                    shuffleQueue()
                                    showPlayerToast("已随机打乱待播队列")
                                },
                                modifier = Modifier.heightIn(min = 36.dp),
                                surfaceStyle = SurfaceStyle.NONE,
                                shapeOverride = pillShape,
                            ) {
                                Text(
                                    text = "随机",
                                    color = glass.secondary,
                                    fontSize = TvType.Body,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = TvSpace.SM, vertical = 4.dp),
                                )
                            }
                            ActionIcon(
                                label = "播放队列",
                                icon = R.drawable.ic_queue,
                                modifier = Modifier
                                    .size(36.dp)
                                    .anchor(listButton)
                                    .focusProperties {
                                        if (canBrowseLyrics) right = lyricFocusRequester
                                    },
                                selected = queue,
                                surfaceStyle = if (queue) SurfaceStyle.RAISED else SurfaceStyle.NONE,
                            ) { queue = !queue }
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
                                horizontalArrangement = Arrangement.spacedBy(TvSpace.SM),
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
                                    modifier = Modifier.weight(1f),
                                )
                                if (player.queue.size > 1) {
                                    GlassAction(
                                        onClick = {
                                            shuffleQueue()
                                            showPlayerToast("已随机打乱待播队列")
                                        },
                                        modifier = Modifier.heightIn(min = 32.dp).focusProperties { left = listButton },
                                        surfaceStyle = SurfaceStyle.QUIET,
                                        shapeOverride = pillShape,
                                    ) {
                                        Text(
                                            text = "打乱",
                                            color = glass.ink,
                                            fontSize = TvType.Body,
                                            modifier = Modifier.padding(horizontal = TvSpace.SM, vertical = 4.dp),
                                        )
                                    }
                                    GlassAction(
                                        onClick = {
                                            clearPendingQueue()
                                            showPlayerToast("已清空待播队列")
                                        },
                                        modifier = Modifier.heightIn(min = 32.dp),
                                        surfaceStyle = SurfaceStyle.QUIET,
                                        shapeOverride = pillShape,
                                    ) {
                                        Text(
                                            text = "清空待播",
                                            color = glass.secondary,
                                            fontSize = TvType.Body,
                                            modifier = Modifier.padding(horizontal = TvSpace.SM, vertical = 4.dp),
                                        )
                                    }
                                }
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
                                    val rowFocus = remember(t.id, index) { FocusRequester() }
                                    val removeFocus = remember(t.id, index) { FocusRequester() }
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
                                    ) {
                                        TrackRow(
                                            index = index,
                                            track = t,
                                            onClick = {
                                                select(t)
                                                queue = false
                                                restoreTarget = listButton
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .focusRequester(rowFocus)
                                                .then(if (current) Modifier.focusRequester(entry) else Modifier)
                                                .focusProperties {
                                                    left = listButton
                                                    if (!current) right = removeFocus
                                                },
                                            inlineActions = false,
                                            isCurrent = current,
                                            isPlaying = current && player.isPlaying,
                                        )
                                        if (!current) {
                                            GlassAction(
                                                onClick = {
                                                    removeQueueItem(t)
                                                    showPlayerToast("已移出《${t.displayTitle()}》")
                                                },
                                                modifier = Modifier
                                                    .heightIn(min = 38.dp)
                                                    .focusRequester(removeFocus)
                                                    .focusProperties { left = rowFocus },
                                                surfaceStyle = SurfaceStyle.QUIET,
                                                shapeOverride = pillShape,
                                            ) {
                                                Text(
                                                    text = "移出",
                                                    color = glass.secondary,
                                                    fontSize = TvType.Body,
                                                    modifier = Modifier.padding(horizontal = TvSpace.SM, vertical = 6.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        LyricPane(
                            lines = player.lyrics,
                            fallbackPosition = player.positionMs,
                            positionFlow = positionFlow,
                            focusRequester = lyricFocusRequester,
                            leftTarget = play,
                            onSeekToLine = { targetMs ->
                                seekTo(track.id, targetMs)
                                showPlayerToast("已跳转到 ${clockTime(targetMs)}")
                            },
                            onInteraction = { epoch++ },
                        )
                    }
                }
            }

            if (hidden) {
                val upNext = player.queue.getOrNull(player.queueIndex + 1)
                if (upNext != null) {
                    Text(
                        text = "即将播放：${upNext.displayTitle()} · ${upNext.artists.joinToString(" · ")}",
                        color = glass.tertiary,
                        fontSize = TvType.Body,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = TvSpace.XXL, vertical = TvSpace.LG),
                    )
                }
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
private fun SeekProgressBar(
    trackId: String,
    fallbackPositionMs: Long,
    positionFlow: StateFlow<Long>?,
    durationMs: Long,
    isPlaying: Boolean,
    buffering: Boolean,
    toggle: () -> Unit,
    seekTo: (String, Long) -> Unit,
    onInteraction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activePositionMs = if (positionFlow != null) {
        positionFlow.collectAsStateWithLifecycle().value
    } else {
        fallbackPositionMs
    }
    var seekFocused by remember { mutableStateOf(false) }
    var previewPosMs by remember(trackId) { mutableStateOf<Long?>(null) }
    var streak by remember(trackId) { mutableIntStateOf(0) }
    var lastStepAtMs by remember(trackId) { mutableLongStateOf(0L) }
    var commitSeq by remember(trackId) { mutableIntStateOf(0) }

    LaunchedEffect(commitSeq, trackId) {
        val target = previewPosMs ?: return@LaunchedEffect
        delay(300L)
        seekTo(trackId, target)
        delay(450L)
        previewPosMs = null
    }

    val shownPositionMs = previewPosMs ?: activePositionMs
    val trackHeight by animateDpAsState(
        targetValue = if (seekFocused) 6.dp else 3.dp,
        animationSpec = tween(TvMotion.FocusMs),
        label = "seek-height",
    )
    val progress = (shownPositionMs.toFloat() / durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        GlassAction(
            onClick = toggle,
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 38.dp)
                .onFocusChanged {
                    seekFocused = it.isFocused
                    if (!it.isFocused) previewPosMs = null
                }
                .testTag("player-seek")
                .onPreviewKeyEvent {
                    if (it.type != KeyEventType.KeyDown) false
                    else when (it.key) {
                        Key.DirectionLeft, Key.DirectionRight -> {
                            onInteraction()
                            val now = android.os.SystemClock.uptimeMillis()
                            streak = if (now - lastStepAtMs > 900L) 0 else streak + 1
                            lastStepAtMs = now
                            val stepMs = when {
                                streak >= 7 -> 30_000L
                                streak >= 3 -> 20_000L
                                else -> 10_000L
                            }
                            val dir = if (it.key == Key.DirectionLeft) -1L else 1L
                            val base = previewPosMs ?: activePositionMs
                            val upper = durationMs.coerceAtLeast(0L)
                            previewPosMs = (base + dir * stepMs).coerceIn(0L, upper)
                            commitSeq++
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
                    text = clockTime(shownPositionMs),
                    color = if (previewPosMs != null) glass.accent else if (seekFocused) glass.ink else glass.secondary,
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
                    text = clockTime(durationMs),
                    color = if (seekFocused) glass.ink else glass.secondary,
                    fontSize = TvType.NumericMeta,
                    style = TvType.TabularStyle,
                )
            }
        }
        val showHint = seekFocused || buffering
        Text(
            text = when {
                seekFocused -> "◀ 快退 · 确认${if (isPlaying) "暂停" else "播放"} · 快进 ▶"
                buffering -> "正在缓冲音频…"
                else -> " "
            },
            color = if (buffering && !seekFocused) glass.accent else glass.secondary,
            fontSize = TvType.Body,
            maxLines = 1,
            modifier = Modifier.graphicsLayer { alpha = if (showHint) 1f else 0f },
        )
    }
}

private fun qualityLabel(quality: String): String = when (quality.lowercase()) {
    "hires", "high" -> "Hi-Res"
    "flac" -> "无损 FLAC"
    "320" -> "高品 320K"
    "128" -> "标准 128K"
    "super" -> "至臻母带"
    else -> quality.uppercase()
}

@Composable
private fun LyricPane(
    lines: List<TimedLyricLine>,
    fallbackPosition: Long,
    positionFlow: StateFlow<Long>? = null,
    focusRequester: FocusRequester = remember { FocusRequester() },
    leftTarget: FocusRequester = remember { FocusRequester() },
    onSeekToLine: (Long) -> Unit = {},
    onInteraction: () -> Unit = {},
) {
    val position = if (positionFlow != null) {
        positionFlow.collectAsStateWithLifecycle().value
    } else {
        fallbackPosition
    }
    var browsingFocused by remember { mutableStateOf(false) }
    var browsingIndex by remember(lines) { mutableStateOf<Int?>(null) }
    var browseIdleTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(browsingFocused, browseIdleTick) {
        if (browsingFocused && browsingIndex != null) {
            delay(4_000L)
            browsingIndex = null
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .testTag("player-lyrics")
            .focusRequester(focusRequester)
            .onFocusChanged {
                browsingFocused = it.isFocused
                if (!it.isFocused) {
                    browsingIndex = null
                } else if (lines.isNotEmpty() && browsingIndex == null) {
                    browsingIndex = activeLyricIndex(lines, position).coerceAtLeast(0)
                }
            }
            .focusable(enabled = lines.isNotEmpty())
            .onPreviewKeyEvent { event ->
                if (!browsingFocused || lines.isEmpty() || event.type != KeyEventType.KeyDown) {
                    return@onPreviewKeyEvent false
                }
                when (event.key) {
                    Key.DirectionUp -> {
                        onInteraction()
                        browseIdleTick++
                        val base = browsingIndex ?: activeLyricIndex(lines, position).coerceAtLeast(0)
                        browsingIndex = (base - 1).coerceAtLeast(0)
                        true
                    }
                    Key.DirectionDown -> {
                        onInteraction()
                        browseIdleTick++
                        val base = browsingIndex ?: activeLyricIndex(lines, position).coerceAtLeast(0)
                        browsingIndex = (base + 1).coerceAtMost(lines.lastIndex)
                        true
                    }
                    Key.DirectionLeft -> {
                        onInteraction()
                        browsingIndex = null
                        leftTarget.requestFocus()
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        onInteraction()
                        val idx = browsingIndex ?: activeLyricIndex(lines, position).coerceAtLeast(0)
                        lines.getOrNull(idx)?.let { selected ->
                            onSeekToLine(selected.startMs)
                            browsingIndex = null
                            leftTarget.requestFocus()
                        }
                        true
                    }
                    else -> false
                }
            },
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
            val active = activeLyricIndex(lines, position).coerceAtLeast(0)
            val focusIdx = if (browsingFocused) browsingIndex ?: active else active
            val state = rememberLazyListState()
            val lineHeight = (72f * LocalFontScale.current.factor).dp
            var lastLinesRef by remember { mutableStateOf<List<TimedLyricLine>?>(null) }
            LaunchedEffect(focusIdx, lines) {
                if (lastLinesRef !== lines) {
                    lastLinesRef = lines
                    state.scrollToItem(focusIdx)
                } else {
                    state.animateScrollToItem(focusIdx)
                }
            }
            LazyColumn(
                Modifier.fillMaxSize().fadingListEdges().focusProperties { canFocus = false },
                state = state,
                userScrollEnabled = false,
                contentPadding = PaddingValues(vertical = ((maxHeight - lineHeight) / 2).coerceAtLeast(0.dp)),
            ) {
                itemsIndexed(lines) { index, line ->
                    val isBrowsedLine = browsingFocused && browsingIndex == index
                    val distance = kotlin.math.abs(index - focusIdx)
                    val targetScale = when {
                        isBrowsedLine -> 1.02f
                        distance == 0 -> 1.0f
                        distance == 1 -> 0.86f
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
                            color = if (isBrowsedLine) glass.accent else glass.ink,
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
            val browsedLine = if (browsingFocused) browsingIndex?.let(lines::getOrNull) else null
            if (browsedLine != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = TvSpace.SM)
                        .background(glass.base.copy(alpha = 0.88f), pillShape)
                        .glassSurface(pillShape, selected = true)
                        .padding(horizontal = TvSpace.MD, vertical = 6.dp),
                ) {
                    Text(
                        text = "${clockTime(browsedLine.startMs)} · 按确认键跳转",
                        color = glass.accent,
                        fontSize = TvType.Body,
                        fontWeight = FontWeight.SemiBold,
                        style = TvType.TabularStyle,
                    )
                }
            }
        }
    }
}
