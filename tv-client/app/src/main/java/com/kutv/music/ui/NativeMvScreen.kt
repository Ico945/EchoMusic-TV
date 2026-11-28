package com.kutv.music.ui

import android.view.TextureView
import android.view.KeyEvent as RemoteKey
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Text
import com.kutv.music.AppGraph
import com.kutv.music.core.model.Track
import com.kutv.music.ui.theme.*
import com.kutv.music.video.*
import kotlinx.coroutines.*

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun NativeMvScreen(track: Track, model: NativeMusicViewModel, close: () -> Unit) {
    val context = LocalContext.current
    val player = remember { ExoPlayer.Builder(context).build().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
    } }
    val controller = remember {
        val source = KugouMvStreamResolver(AppGraph.httpClient, AppGraph.deviceStore::getOrCreate, AppGraph.credentialStore::loadCredentials)
        MvPlaybackController(MvStreamResolver { id, quality -> withContext(Dispatchers.IO) { source.resolve(id, quality) } },
            player, AppGraph.playbackOwnership, onVisibilityChanged = {}, admission = AppGraph.mvResolverAdmission)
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
    fun streamFailure(code: String) {
        android.util.Log.w("EchoNativeMv", "Video unavailable ($code)")
        if (!firstFrame && !standardDefinition && code in setOf("MV_RESOLVE_FAILED", "MV_PLAYBACK_FAILED")) {
            standardDefinition = true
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
        if (claimed && original?.isPlaying == true && original.currentTrack?.id == model.playback.value?.state?.value?.currentTrack?.id)
            model.command { setPlaying(true) }
        close()
    }
    LifecycleResumeEffect(controller) {
        controller.setForeground(true)
        onPauseOrDispose { controller.setForeground(false) }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { firstFrame = true }
            override fun onIsPlayingChanged(value: Boolean) { playing = value }
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.height > 0) aspect = size.width * size.pixelWidthHeightRatio / size.height
            }
            override fun onPlayerError(error: PlaybackException) { streamFailure("MV_PLAYBACK_FAILED") }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) controls = true }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); controller.destroy() }
    }
    LaunchedEffect(track.mvId, attempt, standardDefinition) {
        failed = false
        // Media3 and the music ownership endpoint share the Android main looper.
        // The resolver alone changes to IO, including when Compose supplies a test dispatcher.
        withContext(Dispatchers.Main.immediate) {
            if (standardDefinition) { controller.close(); delay(500) }
            val result = controller.open(requireNotNull(track.mvId), if (standardDefinition) "sd" else "hd")
            if (result.optBoolean("accepted")) claimed = true else streamFailure(result.optString("errorCode"))
        }
    }
    LaunchedEffect(touch, playing, firstFrame) {
        controls = true
        if (playing && firstFrame) { delay(4500); controls = false }
    }
    FullscreenLayer(exit) {
        val entry = remember { FocusRequester() }
        LaunchedEffect(Unit) { entry.requestFocus() }
        Box(Modifier.fillMaxSize().background(if (firstFrame) Color.Black else glass.base).onPreviewKeyEvent { e ->
            val n = e.nativeKeyEvent
            if (n.keyCode == swallowed) { if (n.action == RemoteKey.ACTION_UP) swallowed = -1; return@onPreviewKeyEvent true }
            if (n.action == RemoteKey.ACTION_DOWN) {
                touch++
                if (!controls) { controls = true; swallowed = n.keyCode; return@onPreviewKeyEvent true }
            }
            when (n.keyCode) {
                RemoteKey.KEYCODE_MEDIA_PAUSE, RemoteKey.KEYCODE_MEDIA_PLAY, RemoteKey.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (n.action == RemoteKey.ACTION_DOWN && n.repeatCount == 0 && controller.isOpen) {
                        if (n.keyCode == RemoteKey.KEYCODE_MEDIA_PLAY_PAUSE ||
                            (n.keyCode == RemoteKey.KEYCODE_MEDIA_PLAY) != player.playWhenReady) controller.toggle()
                    }; true
                }
                RemoteKey.KEYCODE_MEDIA_NEXT, RemoteKey.KEYCODE_MEDIA_PREVIOUS -> {
                    if (n.action == RemoteKey.ACTION_DOWN && n.repeatCount == 0) {
                        controller.close(); close()
                        model.command { if (n.keyCode == RemoteKey.KEYCODE_MEDIA_NEXT) next() else previous() }
                    }; true
                }
                else -> false
            }
        }, contentAlignment = Alignment.Center) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val width = minOf(maxWidth, maxHeight * aspect)
                AndroidView(factory = { TextureView(it).apply { isFocusable = false; player.setVideoTextureView(this) } },
                    modifier = Modifier.size(width, width / aspect).then(
                        if (firstFrame && playing) Modifier.testTag("mv-playing-frame") else Modifier), onRelease = { player.clearVideoTextureView(it) })
            }
            if (!firstFrame) Box(Modifier.fillMaxSize().background(glass.base), contentAlignment = Alignment.Center) {
                AmbientBackground(albumPalette(track.artworkUri))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AsyncArtwork(track.artworkUri, Modifier.size(160.dp))
                    Text(if (failed) "当前 MV 暂时无法播放" else "正在打开 MV…", color = glass.ink)
                    if (failed) GlassButton({ standardDefinition = false; attempt++ }) { Text("重试") }
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).padding(18.dp).graphicsLayerAlpha(controls)
                .glassSurface(pillShape, true).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(exit, Modifier.focusRequester(entry)) { Text("返回音乐") }
                if (!failed) GlassButton({ controller.toggle() }) { Text(if (playing) "暂停" else "播放") }
            }
        }
    }
}

private fun Modifier.graphicsLayerAlpha(visible: Boolean) = this.then(Modifier.graphicsLayer { alpha = if (visible) 1f else 0f })
