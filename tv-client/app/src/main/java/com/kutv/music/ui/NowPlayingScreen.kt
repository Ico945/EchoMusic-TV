package com.kutv.music.ui

import android.view.KeyEvent as RemoteKey
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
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
import com.kutv.music.application.playback.LyricsLoadStatus
import com.kutv.music.application.playback.PlayerSnapshot
import com.kutv.music.core.model.*
import com.kutv.music.player.MusicSleepTimerRuntime
import com.kutv.music.ui.components.TvBannerToast
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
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
    TvDialog(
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
    onRetryLyrics: () -> Unit = {},
    onOpenCollection: ((PlayerCollection) -> Unit)? = null,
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
    val artistButton = remember { FocusRequester() }
    val albumButton = remember { FocusRequester() }
    val artists = remember(track) { track.artistLinks() }
    val canOpenArtist = onOpenCollection != null && artists.isNotEmpty()
    val album = remember(track) { track.albumLink() }.takeIf { onOpenCollection != null }
    val aboveQuality = when {
        canOpenArtist -> artistButton
        album != null -> albumButton
        else -> FocusRequester.Cancel
    }
    val aboveTimer = if (album != null) albumButton else aboveQuality
    val qualityButton = remember { FocusRequester() }
    val timerButton = remember { FocusRequester() }
    var last by remember { mutableStateOf(play) }
    var restoreTarget by remember { mutableStateOf(play) }
    var swallowed by remember { mutableIntStateOf(-1) }
    var lyricBrowsingEnabled by remember { mutableStateOf(false) }
    val lyricFocusRequester = remember { FocusRequester() }
    val lyricRetryFocus = remember { FocusRequester() }
    val caption = remember(player.lyrics) { instrumentalCaption(player.lyrics) }
    val lyricsLoading = player.lyrics.isEmpty() && player.lyricsStatus == LyricsLoadStatus.LOADING
    val lyricsFailed = player.lyrics.isEmpty() && player.lyricsStatus == LyricsLoadStatus.FAILED
    val stageCaption = when {
        lyricsLoading -> "正在加载歌词…"
        lyricsFailed -> "歌词加载失败"
        else -> caption
    }
    val canBrowseLyrics = !hidden && !queue && !suspended && caption == null && player.lyrics.isNotEmpty()
    var autoRetriedTrackId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(track.id) {
        if (player.lyricsStatus == LyricsLoadStatus.FAILED && autoRetriedTrackId != track.id) {
            autoRetriedTrackId = track.id
            onRetryLyrics()
        }
    }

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

    // Reset only the idle timer on a remote key, not the entire player composition.
    LaunchedEffect(player.isPlaying, queue, suspended) {
        if (!player.isPlaying) hidden = false
        if (player.isPlaying && !queue && !suspended) {
            snapshotFlow { epoch }.collectLatest {
                delay(10_000)
                restoreTarget = if (last == lyricFocusRequester) play else last
                lyricBrowsingEnabled = false
                hidden = true
            }
        }
    }

    LaunchedEffect(lyricBrowsingEnabled) {
        if (!lyricBrowsingEnabled) return@LaunchedEffect
        if (!canBrowseLyrics) {
            lyricBrowsingEnabled = false
            return@LaunchedEffect
        }
        if (!runCatching { lyricFocusRequester.requestFocus() }.getOrDefault(false)) {
            withFrameNanos { }
            if (!canBrowseLyrics || !runCatching { lyricFocusRequester.requestFocus() }.getOrDefault(false)) {
                lyricBrowsingEnabled = false
            }
        }
    }

    val back: () -> Unit = {
        when {
            queue -> {
                restoreTarget = listButton
                runCatching { listButton.requestFocus() }
                queue = false
            }
            else -> close()
        }
    }

    FullscreenLayer(back, keepScreenOn = true) {
        LaunchedEffect(track.mvId, canOpenArtist, album != null) {
            val lostButton = (track.mvId.isNullOrBlank() && last == buttons[4]) ||
                (!canOpenArtist && last == artistButton) || (album == null && last == albumButton)
            if (!hidden && !queue && !suspended && lostButton) {
                if (!runCatching { play.requestFocus() }.getOrDefault(false)) {
                    withFrameNanos { }
                    runCatching { play.requestFocus() }
                }
            }
        }
        LaunchedEffect(hidden, queue, suspended) {
            if (hidden || queue || suspended) {
                lyricBrowsingEnabled = false
            }
            if (!suspended && !queue) {
                if (hidden) {
                    if (!runCatching { sleep.requestFocus() }.getOrDefault(false)) {
                        withFrameNanos { }
                        runCatching { sleep.requestFocus() }
                    }
                } else {
                    if (!runCatching { restoreTarget.requestFocus() }.getOrDefault(false)) {
                        withFrameNanos { }
                        if (!runCatching { restoreTarget.requestFocus() }.getOrDefault(false)) {
                            runCatching { play.requestFocus() }
                        }
                    }
                }
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .focusProperties {
                    onEnter = {
                        if (!queue) {
                            val target = if (hidden) sleep else restoreTarget
                            if (!runCatching { target.requestFocus() }.getOrDefault(false)) {
                                runCatching { play.requestFocus() }
                            }
                        }
                    }
                }
                .focusGroup()
                .onPreviewKeyEvent { e ->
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
                    if (native.repeatCount == 0 && isPlayerShortcutKey(native.keyCode)) {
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
            val palette = albumPalette(effectiveArtwork)
            AmbientBackground(palette, stage = true)

            // 仅当用户主动从最右列控件按右键时才解锁歌词区获焦，杜绝首次进页/切队列/唤醒时任何误落焦闪现
            val leavingLyrics = caption != null && (lyricBrowsingEnabled || last == lyricFocusRequester)
            LaunchedEffect(caption != null) {
                if (leavingLyrics) {
                    lyricBrowsingEnabled = false
                    if (restoreTarget == lyricFocusRequester) restoreTarget = play
                    last = play
                    if (!queue && !hidden && !suspended) {
                        if (!runCatching { play.requestFocus() }.getOrDefault(false)) {
                            withFrameNanos { }
                            runCatching { play.requestFocus() }
                        }
                    }
                }
            }
            fun Modifier.anchor(r: FocusRequester) =
                focusRequester(r).onFocusChanged {
                    if (it.isFocused && !hidden && (r != lyricFocusRequester || lyricBrowsingEnabled)) {
                        last = r
                    }
                }
            fun Modifier.routeRightToLyrics(): Modifier =
                this.focusProperties { right = if (queue) FocusRequester.Default else FocusRequester.Cancel }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight) {
                            when {
                                canBrowseLyrics -> {
                                    epoch++
                                    lyricBrowsingEnabled = true
                                    true
                                }
                                lyricsFailed && !hidden && !queue && !suspended -> {
                                    epoch++
                                    runCatching { lyricRetryFocus.requestFocus() }
                                    true
                                }
                                else -> false
                            }
                        } else {
                            false
                        }
                    }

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
                val opacity by animateFloatAsState(
                    targetValue = if (hidden) 0f else 1f,
                    animationSpec = tween(if (hidden) 130 else 220),
                    label = "player-controls",
                )

                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(TvSpace.XXS),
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
                                translationY = 98.dp.toPx() * immersion
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
                    ) {
                        BoxWithConstraints(
                            Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Box(
                                Modifier
                                    .size(minOf(maxWidth, maxHeight, 266.dp))
                                    .graphicsLayer {
                                        scaleX = coverScale * (1f + 0.14f * immersion)
                                        scaleY = scaleX
                                        transformOrigin = TransformOrigin(0.5f, 1f)
                                        shadowElevation = 10.dp.toPx()
                                        shape = heroShape
                                    }
                                    .border(1.dp, glass.edge, heroShape)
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
                                modifier = if (suspended) Modifier else Modifier.basicMarquee(iterations = 2),
                                color = glass.ink,
                                fontSize = 25.sp,
                                lineHeight = 31.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (canOpenArtist || album != null) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(TvSpace.XS, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (canOpenArtist) {
                                        PlayerBylineLink(
                                            title = artists.joinToString(" · ") { it.name },
                                            isAlbum = false,
                                            modifier = Modifier.weight(1f, fill = false).anchor(artistButton)
                                                .focusProperties {
                                                    canFocus = !hidden && !queue
                                                    up = FocusRequester.Cancel
                                                    down = qualityButton
                                                    left = FocusRequester.Cancel
                                                    if (album != null) right = albumButton
                                                }
                                                .let { if (album == null) it.routeRightToLyrics() else it },
                                        ) {
                                            restoreTarget = artistButton
                                            onOpenCollection?.invoke(PlayerCollection.Artists(artists))
                                        }
                                    }
                                    if (album != null) {
                                        PlayerBylineLink(
                                            title = album.name.ifBlank { "查看专辑" },
                                            isAlbum = true,
                                            modifier = Modifier.weight(1f, fill = false).anchor(albumButton)
                                                .focusProperties {
                                                    canFocus = !hidden && !queue
                                                    up = FocusRequester.Cancel
                                                    down = if (canOpenArtist) timerButton else qualityButton
                                                    left = if (canOpenArtist) artistButton else FocusRequester.Cancel
                                                }
                                                .routeRightToLyrics(),
                                        ) {
                                            restoreTarget = albumButton
                                            onOpenCollection?.invoke(album)
                                        }
                                    } else if (track.album.isNotBlank()) {
                                        Text(
                                            track.album, Modifier.widthIn(max = 148.dp), color = glass.secondary,
                                            fontSize = TvType.Title, lineHeight = TvType.TitleLine,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = listOf(track.artists.joinToString(" · "), track.album)
                                        .filter(String::isNotBlank).joinToString(" · "),
                                    color = glass.secondary,
                                    fontSize = TvType.Title,
                                    lineHeight = TvType.TitleLine,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val qualityChoices = remember(track.qualities, player.quality) {
                                val available = track.qualities.filter(String::isNotBlank).distinct()
                                if (available.isNotEmpty()) available else listOf("128", "320", "flac")
                            }
                            val activeQuality = player.quality.ifBlank { qualityChoices.first() }
                            val activeQualityState by rememberUpdatedState(activeQuality)
                            val qualityScope = rememberCoroutineScope()
                            var qualityRequestSeq by remember(track.id) { mutableIntStateOf(0) }
                            var deadline by remember { mutableLongStateOf(MusicSleepTimerRuntime.timer?.endsAt ?: 0L) }
                            LaunchedEffect(track.id) {
                                deadline = MusicSleepTimerRuntime.timer?.endsAt ?: 0L
                            }
                            val sleepMinutes by produceState(0, deadline) {
                                while (true) {
                                    val remaining = deadline - System.currentTimeMillis()
                                    value = ((remaining + 59_999L) / 60_000L).toInt().coerceAtLeast(0)
                                    if (remaining <= 0L) break
                                    delay((remaining - 1) % 60_000L + 1)
                                }
                            }
                            Row(
                                Modifier
                                    .graphicsLayer {
                                        alpha = opacity
                                        translationY = -36.dp.toPx() * immersion
                                    }
                                    .focusProperties { canFocus = !hidden },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
                            ) {
                                GlassAction(
                                    onClick = {
                                        if (track.source is PlaybackSource.WebDav) {
                                            showPlayerToast("当前网盘歌曲为原始格式 ${qualityLabel(activeQuality)}")
                                        } else if (qualityChoices.size <= 1) {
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
                                    modifier = Modifier.heightIn(min = 30.dp).anchor(qualityButton)
                                        .focusProperties {
                                            up = aboveQuality
                                            left = FocusRequester.Cancel
                                            down = slider
                                        },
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
                                        val nextMin = listOf(15, 30, 60, 90).firstOrNull { it > sleepMinutes } ?: 0
                                        val timer = MusicSleepTimerRuntime.timer
                                        if (timer != null) {
                                            timer.setMinutes(nextMin)
                                            deadline = timer.endsAt
                                            showPlayerToast(
                                                if (nextMin == 0) "已关闭睡眠定时" else "将在 $nextMin 分钟后暂停播放",
                                            )
                                        } else {
                                            showPlayerToast("播放服务尚未就绪")
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 30.dp).anchor(timerButton)
                                        .focusProperties {
                                            up = aboveTimer
                                            down = slider
                                        }
                                        .let { m ->
                                            if (track.mvId.isNullOrBlank() || actions == null) m.routeRightToLyrics() else m
                                        },
                                    selected = sleepMinutes > 0,
                                    surfaceStyle = if (sleepMinutes > 0) SurfaceStyle.RAISED else SurfaceStyle.QUIET,
                                    shapeOverride = pillShape,
                                ) {
                                    Text(
                                        text = if (sleepMinutes > 0) "定时 ${sleepMinutes}分" else "定时",
                                        color = if (sleepMinutes > 0) glass.accent else glass.secondary,
                                        fontSize = TvType.Body,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = TvSpace.SM, vertical = 2.dp),
                                    )
                                }
                                if (!track.mvId.isNullOrBlank() && actions != null) {
                                    GlassAction(
                                        onClick = {
                                            restoreTarget = last
                                            actions.mv(track)
                                        },
                                        modifier = Modifier.heightIn(min = 30.dp).anchor(buttons[4])
                                            .focusProperties {
                                                up = aboveTimer
                                                down = slider
                                            }
                                            .routeRightToLyrics(),
                                    ) {
                                        Icon(painterResource(R.drawable.ic_mv), "切换 MV",
                                            Modifier.padding(horizontal = TvSpace.SM).size(20.dp), tint = glass.ink)
                                    }
                                }
                            }
                        }
                    }

                    Column(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                alpha = opacity
                                translationY = 18.dp.toPx() * immersion
                            }
                            .focusProperties { canFocus = !hidden },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(TvSpace.XS),
                    ) {
                        SeekProgressBar(
                            trackId = track.id,
                            fallbackPositionMs = if (hidden || suspended) positionFlow?.value ?: player.positionMs
                                else player.positionMs,
                            positionFlow = if (hidden || suspended) null else positionFlow,
                            durationMs = player.durationMs,
                            isPlaying = player.isPlaying,
                            buffering = player.buffering,
                            hidden = hidden,
                            toggle = toggle,
                            seekTo = seekTo,
                            onInteraction = { epoch++ },
                            modifier = Modifier.anchor(slider).focusProperties {
                                up = qualityButton
                                down = play
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                            },
                        )

                        // 上排居中主播控：[ 上一首 — 纯白高亮播放/暂停 — 下一首 ]
                        val playPulse = if (player.buffering && !hidden && !suspended) {
                            val transition = rememberInfiniteTransition(label = "play-buffer")
                            transition.animateFloat(
                                initialValue = 1f,
                                targetValue = 0.62f,
                                animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
                                label = "play-buffer-alpha",
                            )
                        } else null
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(TvSpace.LG),
                        ) {
                            ActionIcon(
                                label = "上一首",
                                icon = R.drawable.ic_prev,
                                modifier = Modifier.size(42.dp).anchor(buttons[0])
                                    .focusProperties {
                                        up = slider
                                        left = FocusRequester.Cancel
                                    },
                                surfaceStyle = SurfaceStyle.NONE,
                                onClick = previous,
                            )
                            GlassAction(
                                onClick = toggle,
                                modifier = Modifier
                                    .size(56.dp)
                                    .graphicsLayer { alpha = playPulse?.value ?: 1f }
                                    .anchor(play)
                                    .focusProperties { up = slider; down = listButton }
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
                                    .focusProperties { up = slider }
                                    .routeRightToLyrics(),
                                surfaceStyle = SurfaceStyle.NONE,
                                onClick = next,
                            )
                        }

                        // 队列在播放键正下方，打乱和清空只在队列内提供。
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            ActionIcon(
                                label = listOf("顺序播放", "单曲循环", "列表循环")
                                    .getOrElse(player.repeatMode) { "顺序播放" },
                                icon = if (player.repeatMode == 1) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                                modifier = Modifier.size(36.dp).anchor(buttons[2])
                                    .focusProperties {
                                        up = play
                                        down = FocusRequester.Cancel
                                        left = FocusRequester.Cancel
                                    },
                                selected = player.repeatMode != 0,
                                surfaceStyle = if (player.repeatMode != 0) SurfaceStyle.RAISED else SurfaceStyle.NONE,
                            ) {
                                repeatTriggeredByUser = true
                                mode()
                            }
                            GlassAction(
                                onClick = {
                                    if (player.queue.isEmpty()) showPlayerToast("队列为空")
                                    else if (queue) back() else queue = true
                                },
                                modifier = Modifier.heightIn(min = 38.dp).anchor(listButton)
                                    .focusProperties {
                                        up = play
                                        down = FocusRequester.Cancel
                                    }.testTag("player-queue"),
                                selected = queue,
                                surfaceStyle = if (queue) SurfaceStyle.RAISED else SurfaceStyle.QUIET,
                            ) {
                                Row(
                                    Modifier.padding(horizontal = TvSpace.SM),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(painterResource(R.drawable.ic_queue), "播放队列",
                                        Modifier.size(18.dp), tint = glass.ink)
                                    Text("队列 ${player.queue.size}", fontSize = TvType.Body, color = glass.ink,
                                        style = TvType.TabularStyle, maxLines = 1)
                                }
                            }
                            val liked = actions != null && track.favoriteKey() in actions.favorites
                            ActionIcon(
                                label = if (liked) "取消收藏" else "收藏",
                                icon = if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart,
                                modifier = Modifier.size(36.dp).anchor(buttons[3])
                                    .focusProperties {
                                        up = play
                                        down = FocusRequester.Cancel
                                    }
                                    .routeRightToLyrics(),
                                selected = liked,
                                surfaceStyle = if (liked) SurfaceStyle.RAISED else SurfaceStyle.NONE,
                            ) {
                                if (actions != null) {
                                    restoreTarget = last
                                    actions.favorite(track)
                                }
                            }
                        }
                    }
                }

                // 右侧歌词 / 播放队列舞台
                Box(
                    Modifier.weight(1.12f).fillMaxHeight().paneMotion(if (queue) 1 else 0, 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (queue) {
                        QueuePane(
                            player = player,
                            listButton = listButton,
                            select = { select(it); back() },
                            shuffle = shuffleQueue,
                            remove = removeQueueItem,
                            clearPending = clearPendingQueue,
                        )
                    } else if (stageCaption != null) {
                        CompositionLocalProvider(LocalAlbumAccent provides palette.first()) {
                            ListeningStage(
                                caption = stageCaption,
                                isPlaying = player.isPlaying && !suspended,
                                onRetryLyrics = if (lyricsFailed) onRetryLyrics else null,
                                retryFocusRequester = lyricRetryFocus,
                                leftTarget = play,
                                controlsHidden = hidden,
                            )
                        }
                    } else {
                        LyricPane(
                            lines = player.lyrics,
                            fallbackPosition = if (suspended) positionFlow?.value ?: player.positionMs else player.positionMs,
                            positionFlow = if (suspended) null else positionFlow,
                            modifier = Modifier.anchor(lyricFocusRequester),
                            leftTarget = play,
                            hidden = hidden,
                            focusEnabled = lyricBrowsingEnabled && !hidden && !queue && !suspended,
                            onExitLyrics = { lyricBrowsingEnabled = false },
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
    hidden: Boolean = false,
    toggle: () -> Unit,
    seekTo: (String, Long) -> Unit,
    onInteraction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val positionState = positionFlow?.collectAsStateWithLifecycle()
    var seekFocused by remember { mutableStateOf(false) }
    LaunchedEffect(hidden) {
        if (hidden) seekFocused = false
    }
    var previewPosMs by remember(trackId) { mutableStateOf<Long?>(null) }
    var streak by remember(trackId) { mutableIntStateOf(0) }
    var lastStepAtMs by remember(trackId) { mutableLongStateOf(0L) }
    var lastDirection by remember(trackId) { mutableIntStateOf(0) }
    var commitSeq by remember(trackId) { mutableIntStateOf(0) }

    LaunchedEffect(commitSeq, trackId) {
        val target = previewPosMs ?: return@LaunchedEffect
        delay(300L)
        seekTo(trackId, target)
        delay(450L)
        previewPosMs = null
    }

    val positionProvider = remember(positionState, fallbackPositionMs, previewPosMs) {
        { previewPosMs ?: (positionState?.value ?: fallbackPositionMs) }
    }
    val durationProvider = remember(durationMs) { { durationMs } }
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
                    seekFocused = !hidden && it.isFocused
                    if (!it.isFocused) lastDirection = 0
                }
                .testTag("player-seek")
                .onPreviewKeyEvent {
                    if (it.type != KeyEventType.KeyDown) false
                    else when (it.key) {
                        Key.DirectionLeft, Key.DirectionRight -> {
                            onInteraction()
                            val now = android.os.SystemClock.uptimeMillis()
                            val dir = if (it.key == Key.DirectionLeft) -1 else 1
                            streak = if (now - lastStepAtMs > 900L || dir != lastDirection) 0 else streak + 1
                            lastStepAtMs = now
                            lastDirection = dir
                            val basePosition = previewPosMs ?: (positionState?.value ?: fallbackPositionMs)
                            previewPosMs = seekPreview(basePosition, durationMs, dir, streak)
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
                SeekTimeText(
                    positionProvider = positionProvider,
                    color = if (previewPosMs != null) glass.accent else if (seekFocused) glass.ink else glass.secondary,
                )
                PlaybackTimeline(
                    positionProvider = positionProvider,
                    durationProvider = durationProvider,
                    focused = seekFocused,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = clockTime(durationMs),
                    color = if (seekFocused) glass.ink else glass.secondary,
                    fontSize = TvType.NumericMeta,
                    style = TvType.TabularStyle,
                )
            }
        }
        val showHint = !hidden && (seekFocused || buffering)
        Text(
            text = when {
                seekFocused && durationMs <= 0L -> "等待获取歌曲时长"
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

@Composable
private fun SeekTimeText(
    positionProvider: () -> Long,
    color: Color,
) {
    val label by remember(positionProvider) {
        derivedStateOf { clockTime(positionProvider()) }
    }
    Text(
        text = label,
        color = color,
        fontSize = TvType.NumericMeta,
        style = TvType.TabularStyle,
    )
}

private fun qualityLabel(quality: String): String = when (quality.lowercase()) {
    "hires", "high" -> "Hi-Res"
    "flac" -> "无损 FLAC"
    "320" -> "高品 320K"
    "128" -> "标准 128K"
    "super" -> "至臻母带"
    "cloud" -> "酷狗云盘"
    "webdav" -> "网盘"
    else -> quality.uppercase()
}

private val lyricAnimSpec = tween<Float>(TvMotion.LyricMs, easing = FastOutSlowInEasing)

// Drive the text and the accent from the same fractional row, including
// midway through a reversed scroll. No independent animator per visible line.
internal fun lyricEmphasis(distance: Float, center: Float, near: Float, next: Float, far: Float): Float =
    when {
        distance < 1f -> center + (near - center) * distance
        distance < 2f -> near + (next - near) * (distance - 1f)
        distance < 3f -> next + (far - next) * (distance - 2f)
        else -> far
    }

@Composable
private fun LyricPane(
    lines: List<TimedLyricLine>,
    fallbackPosition: Long,
    positionFlow: StateFlow<Long>? = null,
    modifier: Modifier = Modifier,
    leftTarget: FocusRequester,
    hidden: Boolean = false,
    focusEnabled: Boolean = false,
    onExitLyrics: () -> Unit = {},
    onSeekToLine: (Long) -> Unit = {},
    onInteraction: () -> Unit = {},
) {
    val position = positionFlow?.collectAsStateWithLifecycle()
    val active by remember(lines, position, fallbackPosition) {
        derivedStateOf { activeLyricIndex(lines, position?.value ?: fallbackPosition).coerceAtLeast(0) }
    }
    var browsingFocused by remember { mutableStateOf(false) }
    var browsingIndex by remember(lines) { mutableStateOf<Int?>(null) }
    var browseIdleTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(hidden, focusEnabled) {
        if (hidden || !focusEnabled) {
            browsingFocused = false
            browsingIndex = null
        }
    }

    LaunchedEffect(browsingFocused, browseIdleTick) {
        if (browsingFocused && browsingIndex != null) {
            delay(4_000L)
            browsingIndex = null
        }
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .testTag("player-lyrics")
            .onFocusChanged {
                val activeFocus = focusEnabled && !hidden && it.isFocused
                val wasFocused = browsingFocused
                browsingFocused = activeFocus
                if (!activeFocus) {
                    browsingIndex = null
                    if (wasFocused) onExitLyrics()
                } else if (lines.isNotEmpty() && browsingIndex == null) {
                    browsingIndex = active
                }
            }
            .focusProperties {
                canFocus = focusEnabled && lines.isNotEmpty() && !hidden
                up = FocusRequester.Cancel
                down = FocusRequester.Cancel
                right = FocusRequester.Cancel
            }
            .focusable(enabled = focusEnabled && lines.isNotEmpty() && !hidden)
            .onPreviewKeyEvent { event ->
                if (!browsingFocused || lines.isEmpty() || event.type != KeyEventType.KeyDown) {
                    return@onPreviewKeyEvent false
                }
                when (event.key) {
                    Key.DirectionUp -> {
                        onInteraction()
                        browseIdleTick++
                        val base = browsingIndex ?: active
                        browsingIndex = (base - 1).coerceAtLeast(0)
                        true
                    }
                    Key.DirectionDown -> {
                        onInteraction()
                        browseIdleTick++
                        val base = browsingIndex ?: active
                        browsingIndex = (base + 1).coerceAtMost(lines.lastIndex)
                        true
                    }
                    Key.DirectionRight -> true
                    Key.DirectionLeft -> {
                        onInteraction()
                        browsingFocused = false
                        browsingIndex = null
                        leftTarget.requestFocus()
                        onExitLyrics()
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        onInteraction()
                        val idx = browsingIndex ?: active
                        browsingFocused = false
                        browsingIndex = null
                        lines.getOrNull(idx)?.let { selected ->
                            onSeekToLine(selected.startMs)
                        }
                        leftTarget.requestFocus()
                        onExitLyrics()
                        true
                    }
                    else -> false
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        if (lines.isNotEmpty()) {
            val focusIdx = if (browsingFocused) browsingIndex ?: active else active
            val state = rememberLazyListState(initialFirstVisibleItemIndex = focusIdx)
            val lineHeight = (76f * LocalFontScale.current.factor).dp
            val rowPx = with(LocalDensity.current) { lineHeight.roundToPx() }
            // Centred padding places row i at the centre when the scroll offset is zero.
            // Only draw/layer callbacks read this value. Scrolling does not recompose text.
            val centerRow by remember(state, rowPx) {
                derivedStateOf { state.firstVisibleItemIndex + state.firstVisibleItemScrollOffset.toFloat() / rowPx }
            }
            var lastLinesRef by remember { mutableStateOf<List<TimedLyricLine>?>(null, referentialEqualityPolicy()) }
            LaunchedEffect(focusIdx, lines) {
                if (lastLinesRef !== lines) {
                    lastLinesRef = lines
                    state.scrollToItem(focusIdx)
                } else {
                    // Fixed-height rows and centred padding make offset zero the
                    // target. A long seek needs a short landing, not a trip past
                    // every intermediate line. Cancelling retargets from here.
                    val visible = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == focusIdx }
                    if (visible == null) {
                        val direction = if (focusIdx > state.firstVisibleItemIndex) 1 else -1
                        state.scrollToItem(focusIdx, -direction * rowPx / 2)
                    }
                    val distance = (focusIdx - state.firstVisibleItemIndex) * rowPx - state.firstVisibleItemScrollOffset
                    if (distance != 0) {
                        state.animateScrollBy(
                            distance.toFloat(),
                            if (browsingFocused) tween(TvMotion.FocusMs, easing = LinearOutSlowInEasing)
                            else lyricAnimSpec,
                        )
                    }
                }
            }
            LazyColumn(
                Modifier.fillMaxSize().fadingListEdges().focusProperties { canFocus = false },
                state = state,
                userScrollEnabled = false,
                contentPadding = PaddingValues(vertical = ((maxHeight - lineHeight) / 2).coerceAtLeast(0.dp)),
            ) {
                itemsIndexed(lines, contentType = { _, _ -> "lyric" }) { index, line ->
                    val isBrowsedLine = browsingFocused && browsingIndex == index
                    val dark = glass.dark
                    val accent = glass.accent
                    Box(
                        Modifier.height(lineHeight).fillMaxWidth().drawBehind {
                            val strength = 1f - kotlin.math.abs(index - centerRow)
                            if (strength > 0.01f) {
                                val height = 26.dp.toPx() * (0.45f + 0.55f * strength)
                                drawRoundRect(
                                    color = accent, alpha = strength,
                                    topLeft = Offset(0f, center.y - height / 2f),
                                    size = Size(4.dp.toPx(), height),
                                    cornerRadius = CornerRadius(2.dp.toPx()),
                                )
                            }
                        },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = line.text,
                            color = if (isBrowsedLine) glass.accent else glass.ink,
                            fontSize = 26.sp,
                            lineHeight = 34.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = TvSpace.LG, end = TvSpace.SM).graphicsLayer {
                                val distance = kotlin.math.abs(index - centerRow)
                                val peak = if (browsingFocused && browsingIndex != null) 1.02f else 1f
                                scaleX = lyricEmphasis(distance, peak, 0.88f, 0.81f, 0.76f)
                                scaleY = scaleX
                                alpha = if (dark) lyricEmphasis(distance, 1f, 0.58f, 0.34f, 0.18f)
                                    else lyricEmphasis(distance, 1f, 0.76f, 0.54f, 0.38f)
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            },
                        )
                    }
                }
            }
            val browsedLine = if (focusEnabled && !hidden && browsingFocused) browsingIndex?.let(lines::getOrNull) else null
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
                        text = "${clockTime(browsedLine.startMs)} · 按确认键跳转 · ◀ 返回",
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
