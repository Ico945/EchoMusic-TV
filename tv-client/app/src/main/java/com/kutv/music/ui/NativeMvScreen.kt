package com.kutv.music.ui

import android.view.TextureView
import android.view.KeyEvent as RemoteKey
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.AppGraph
import com.kutv.music.R
import com.kutv.music.core.model.Track
import com.kutv.music.ui.components.TvBannerToast
import com.kutv.music.ui.theme.*
import com.kutv.music.video.*
import kotlinx.coroutines.*

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun NativeMvScreen(
    track: Track,
    model: NativeMusicViewModel,
    externalToast: ToastNotice? = null,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var switchingQuality by remember { mutableStateOf(false) }
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true,
            )
        }
    }
    val controller = remember {
        val source = KugouMvStreamResolver(
            AppGraph.httpClient,
            AppGraph.deviceStore::getOrCreate,
            AppGraph.credentialStore::loadCredentials,
        )
        MvPlaybackController(
            MvStreamResolver { id, quality -> withContext(Dispatchers.IO) { source.resolve(id, quality) } },
            player,
            AppGraph.playbackOwnership,
            onVisibilityChanged = {},
            admission = AppGraph.mvResolverAdmission,
        )
    }

    var firstFrame by remember { mutableStateOf(false) }
    var aspect by remember { mutableFloatStateOf(16f / 9f) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var standardDefinition by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var controls by remember { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) }
    var swallowed by remember { mutableIntStateOf(-1) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }

    var localToast by remember { mutableStateOf<ToastNotice?>(null) }
    var localToastSeq by remember { mutableLongStateOf(0L) }

    fun showMvToast(text: String, isError: Boolean = false) {
        localToastSeq++
        localToast = ToastNotice(id = localToastSeq, text = text, isError = isError)
    }

    LaunchedEffect(localToast?.id) {
        if (localToast != null) {
            delay(TvMotion.BannerMs)
            localToast = null
        }
    }
    val activeToast = localToast ?: externalToast

    fun streamFailure(code: String) {
        android.util.Log.w("EchoNativeMv", "Video unavailable ($code)")
        if (!firstFrame && !standardDefinition && code in setOf("MV_RESOLVE_FAILED", "MV_PLAYBACK_FAILED")) {
            standardDefinition = true
            showMvToast("高清暂不可用，已尝试标清源")
        } else {
            failed = true
        }
        firstFrame = false
        controls = true
    }

    val original = remember { model.playback.value?.state?.value }
    var claimed by remember { mutableStateOf(false) }
    val exit = {
        controller.close()
        if (claimed && original?.isPlaying == true &&
            original.currentTrack?.id == model.playback.value?.state?.value?.currentTrack?.id
        ) {
            model.command { setPlaying(true) }
        }
        close()
    }

    LifecycleResumeEffect(controller) {
        controller.setForeground(true)
        onPauseOrDispose { controller.setForeground(false) }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrame = true
                durationMs = player.duration.coerceAtLeast(0L)
            }
            override fun onIsPlayingChanged(value: Boolean) { playing = value }
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.height > 0) aspect = size.width * size.pixelWidthHeightRatio / size.height
            }
            override fun onPlayerError(error: PlaybackException) { streamFailure("MV_PLAYBACK_FAILED") }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) durationMs = player.duration.coerceAtLeast(0L)
                if (state == Player.STATE_ENDED) controls = true
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); controller.destroy() }
    }

    LaunchedEffect(track.mvId, attempt, standardDefinition) {
        failed = false
        withContext(Dispatchers.Main.immediate) {
            if (standardDefinition) {
                controller.close()
                delay(500)
            }
            val result = controller.open(requireNotNull(track.mvId), if (standardDefinition) "sd" else "hd")
            if (result.optBoolean("accepted")) claimed = true
            else streamFailure(result.optString("errorCode"))
        }
    }

    // 仅在可见且播放中同步 MV 进度
    LaunchedEffect(playing, firstFrame) {
        while (playing && firstFrame) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.coerceAtLeast(0L)
            delay(500)
        }
    }

    LaunchedEffect(touch, playing, firstFrame) {
        controls = true
        if (playing && firstFrame) {
            delay(4500)
            controls = false
        }
    }

    fun seekRelative(deltaMs: Long) {
        val total = player.duration.coerceAtLeast(0L)
        if (total <= 0L) return
        val target = (player.currentPosition + deltaMs).coerceIn(0L, total)
        player.seekTo(target)
        positionMs = target
        durationMs = total
        touch++
    }

    FullscreenLayer(exit, keepScreenOn = true) {
        val exitFocus = remember { FocusRequester() }
        val playFocus = remember { FocusRequester() }
        val seekFocus = remember { FocusRequester() }
        val retryFocus = remember { FocusRequester() }
        val sleepFocus = remember { FocusRequester() }
        var lastControl by remember { mutableStateOf(exitFocus) }

        // 控制条隐藏/唤醒及失败重连时的精确焦点恢复，杜绝唤醒后焦点丢失
        LaunchedEffect(controls, failed, firstFrame) {
            withFrameNanos { }
            when {
                failed -> runCatching { retryFocus.requestFocus() }.getOrDefault(false) || exitFocus.requestFocus()
                !controls && firstFrame -> sleepFocus.requestFocus()
                controls -> {
                    val target = if (firstFrame) lastControl else exitFocus
                    if (!runCatching { target.requestFocus() }.getOrDefault(false)) {
                        if (!runCatching { playFocus.requestFocus() }.getOrDefault(false)) {
                            exitFocus.requestFocus()
                        }
                    }
                }
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(if (firstFrame) Color.Black else glass.base)
                .onPreviewKeyEvent { e ->
                    val n = e.nativeKeyEvent
                    if (n.keyCode == swallowed) {
                        if (n.action == RemoteKey.ACTION_UP) swallowed = -1
                        return@onPreviewKeyEvent true
                    }
                    if (n.action == RemoteKey.ACTION_DOWN) {
                        touch++
                        if (!controls && firstFrame && !failed) {
                            controls = true
                            swallowed = n.keyCode
                            return@onPreviewKeyEvent true
                        }
                    }
                    when (n.keyCode) {
                        RemoteKey.KEYCODE_MEDIA_PAUSE,
                        RemoteKey.KEYCODE_MEDIA_PLAY,
                        RemoteKey.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            if (n.action == RemoteKey.ACTION_DOWN && n.repeatCount == 0 && controller.isOpen) {
                                if (n.keyCode == RemoteKey.KEYCODE_MEDIA_PLAY_PAUSE ||
                                    (n.keyCode == RemoteKey.KEYCODE_MEDIA_PLAY) != player.playWhenReady
                                ) {
                                    controller.toggle()
                                }
                            }
                            true
                        }
                        RemoteKey.KEYCODE_MEDIA_NEXT,
                        RemoteKey.KEYCODE_MEDIA_PREVIOUS -> {
                            if (n.action == RemoteKey.ACTION_DOWN && n.repeatCount == 0) {
                                controller.close()
                                close()
                                model.command {
                                    if (n.keyCode == RemoteKey.KEYCODE_MEDIA_NEXT) next() else previous()
                                }
                            }
                            true
                        }
                        else -> false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val width = minOf(maxWidth, maxHeight * aspect)
                AndroidView(
                    factory = {
                        TextureView(it).apply {
                            isFocusable = false
                            player.setVideoTextureView(this)
                        }
                    },
                    modifier = Modifier
                        .size(width, width / aspect)
                        .then(if (firstFrame && playing) Modifier.testTag("mv-playing-frame") else Modifier),
                    onRelease = { player.clearVideoTextureView(it) },
                )
            }

            if (!firstFrame) {
                Box(Modifier.fillMaxSize().background(glass.base), contentAlignment = Alignment.Center) {
                    AmbientBackground(albumPalette(track.artworkUri))
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(TvSpace.MD),
                    ) {
                        Box(
                            Modifier
                                .size(176.dp)
                                .clip(RoundedCornerShape(TvRadius.LG))
                                .background(glass.surfaceRaised)
                        ) {
                            AsyncArtwork(track.artworkUri, Modifier.fillMaxSize())
                        }
                        Text(
                            text = if (failed) "当前 MV 暂时无法播放" else "正在打开 MV…",
                            color = glass.ink,
                            fontSize = TvType.SectionTitle,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${track.displayTitle()} · ${track.artists.joinToString(" · ")}",
                            color = glass.secondary,
                            fontSize = TvType.Body,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (failed) {
                            GlassButton(
                                onClick = { standardDefinition = false; attempt++ },
                                modifier = Modifier.focusRequester(retryFocus),
                                emphasis = ButtonEmphasis.PRIMARY,
                            ) {
                                Text("重试", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            val overlayAlpha by animateFloatAsState(
                targetValue = if (controls) 1f else 0f,
                animationSpec = tween(TvMotion.StateFadeMs),
                label = "mv-controls-alpha",
            )

            // 顶部渐隐信息浮层：曲名、歌手与清晰度标识
            if (firstFrame && (controls || overlayAlpha > 0f)) {
                Row(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .graphicsLayer { alpha = overlayAlpha }
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent),
                            )
                        )
                        .padding(horizontal = TvSpace.XXL, vertical = TvSpace.LG),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TvSpace.XXS)) {
                        Text(
                            text = track.displayTitle(),
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = track.artists.joinToString(" · "),
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = TvType.Body,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        Modifier
                            .background(Color.White.copy(alpha = 0.16f), pillShape)
                            .padding(horizontal = TvSpace.SM, vertical = 6.dp),
                    ) {
                        Text(
                            text = if (standardDefinition) "SD 标清" else "HD 高清",
                            color = Color.White,
                            fontSize = TvType.Body,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // 底部悬浮播控栏（隐藏时禁用 canFocus）
            if (controls || overlayAlpha > 0f) {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = TvSpace.XXL, vertical = TvSpace.LG)
                        .widthIn(max = 760.dp)
                        .fillMaxWidth()
                        .graphicsLayer { alpha = overlayAlpha }
                        .focusProperties { canFocus = controls }
                        .focusGroup()
                        .glassSurface(RoundedCornerShape(TvRadius.XL), selected = true)
                        .padding(horizontal = TvSpace.LG, vertical = TvSpace.SM),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(TvSpace.XS),
                ) {
                    if (firstFrame && !failed) {
                        var seekFocused by remember { mutableStateOf(false) }
                        val barHeight by animateDpAsState(
                            targetValue = if (seekFocused) 6.dp else 3.dp,
                            animationSpec = tween(TvMotion.FocusMs),
                            label = "mv-seek-height",
                        )
                        val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                        GlassAction(
                            onClick = { controller.toggle(); touch++ },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp)
                                .focusRequester(seekFocus)
                                .onFocusChanged {
                                    seekFocused = it.isFocused
                                    if (it.isFocused) lastControl = seekFocus
                                }
                                .onPreviewKeyEvent {
                                    if (it.type != KeyEventType.KeyDown) false
                                    else when (it.key) {
                                        Key.DirectionLeft -> {
                                            seekRelative(-10_000L)
                                            true
                                        }
                                        Key.DirectionRight -> {
                                            seekRelative(10_000L)
                                            true
                                        }
                                        else -> false
                                    }
                                },
                            size = FocusSize.ROW,
                            surfaceStyle = SurfaceStyle.QUIET,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = TvSpace.SM),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(TvSpace.SM),
                            ) {
                                Text(
                                    text = clockTime(positionMs),
                                    color = if (seekFocused) glass.ink else glass.secondary,
                                    fontSize = TvType.NumericMeta,
                                    style = TvType.TabularStyle,
                                )
                                Box(Modifier.weight(1f).height(14.dp), contentAlignment = Alignment.CenterStart) {
                                    Box(Modifier.fillMaxWidth().height(barHeight).background(glass.hairline, pillShape))
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        if (progress > 0f) {
                                            Box(
                                                Modifier
                                                    .weight(progress)
                                                    .height(barHeight)
                                                    .background(if (seekFocused) glass.ink else glass.accent, pillShape)
                                            )
                                        }
                                        if (seekFocused) {
                                            Box(Modifier.size(12.dp).background(glass.pureControlBg, CircleShape))
                                        }
                                        Spacer(Modifier.weight((1f - progress).coerceAtLeast(0.0001f)))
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
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(TvSpace.SM),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassButton(
                            onClick = exit,
                            modifier = Modifier
                                .focusRequester(exitFocus)
                                .onFocusChanged { if (it.isFocused) lastControl = exitFocus },
                            emphasis = ButtonEmphasis.SECONDARY,
                        ) {
                            Icon(painterResource(R.drawable.ic_back), null, Modifier.size(16.dp), tint = glass.ink)
                            Spacer(Modifier.width(6.dp))
                            Text("返回音乐", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                        }
                        if (!failed) {
                            GlassButton(
                                onClick = { controller.toggle(); touch++ },
                                modifier = Modifier
                                    .focusRequester(playFocus)
                                    .onFocusChanged { if (it.isFocused) lastControl = playFocus },
                                emphasis = ButtonEmphasis.PURE_LIGHT,
                            ) {
                                Icon(
                                    painter = painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = glass.pureControlInk,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (playing) "暂停" else "播放",
                                    fontSize = TvType.Title,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            if (firstFrame) {
                                val nextSd = !standardDefinition
                                GlassButton(
                                    onClick = {
                                        if (!switchingQuality) {
                                            switchingQuality = true
                                            touch++
                                            scope.launch {
                                                try {
                                                    val targetQuality = if (nextSd) "sd" else "hd"
                                                    val res = controller.setQuality(targetQuality)
                                                    if (res.optBoolean("accepted")) {
                                                        standardDefinition = nextSd
                                                        showMvToast(if (nextSd) "已切换为 SD 标清" else "已切换为 HD 高清")
                                                    } else {
                                                        showMvToast("当前清晰度暂不可用", isError = true)
                                                    }
                                                } finally {
                                                    switchingQuality = false
                                                }
                                            }
                                        }
                                    },
                                    emphasis = ButtonEmphasis.SECONDARY,
                                ) {
                                    Text(
                                        text = when {
                                            switchingQuality -> "切换中…"
                                            standardDefinition -> "切至高清"
                                            else -> "切至标清"
                                        },
                                        fontSize = TvType.Title,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!controls && firstFrame && !failed) {
                Box(Modifier.fillMaxSize().focusRequester(sleepFocus).focusable())
            }

            TvBannerToast(
                message = activeToast?.text,
                isError = activeToast?.isError == true,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}
