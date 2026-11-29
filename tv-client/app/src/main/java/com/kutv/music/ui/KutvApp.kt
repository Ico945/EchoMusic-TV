package com.kutv.music.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.tv.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kutv.music.ui.theme.*
import androidx.compose.ui.platform.testTag
import android.os.SystemClock
import kotlinx.coroutines.delay
import com.kutv.music.application.playback.PlayerSnapshot
import com.kutv.music.application.settings.TvSettingsRepository
import com.kutv.music.direct.KugouSessionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun KutvApp(model: NativeMusicViewModel, onExit: () -> Unit) {
    LaunchedEffect(model) {
        withFrameNanos { }
        model.start()
    }
    val data by model.dataConnection.collectAsStateWithLifecycle()
    val session = if (data == DataConnection.READY) model.session.collectAsStateWithLifecycle().value else null
    val account = session as? KugouSessionState.LoggedIn
    val facade by model.playback.collectAsStateWithLifecycle()
    val idle = remember { MutableStateFlow(PlayerSnapshot()) }
    val player by (facade?.state ?: idle).collectAsStateWithLifecycle()
    LifecycleStartEffect(facade, player.currentTrack != null) {
        facade?.setPositionUpdatesRequested(player.currentTrack != null)
        onStopOrDispose { facade?.setPositionUpdatesRequested(false) }
    }
    val message by model.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(message, player.error?.errorId) {
        val text = message ?: player.error?.message ?: return@LaunchedEffect
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        if (message != null) model.dismissMessage()
        else player.error?.let { facade?.clearError(it.errorId) }
    }

    var tab by rememberSaveable { mutableStateOf(TopDestination.HOME) }
    var overlay by rememberSaveable { mutableStateOf<TopDestination?>(null) }
    var playerVisible by rememberSaveable { mutableStateOf(false) }
    var loginVisible by rememberSaveable { mutableStateOf(false) }
    val focus = remember { ShellFocus() }
    var loginOrigin by remember { mutableStateOf<FocusRequester?>(null) }
    var restoreLogin by remember { mutableStateOf(false) }
    var playerOrigin by remember { mutableStateOf<FocusRequester?>(null) }
    LaunchedEffect(model) {
        model.playerRequests.collect {
            playerOrigin = focus.current
            playerVisible = true
        }
    }
    var restoreDock by remember { mutableStateOf(false) }
    var exitDeadline by remember { mutableLongStateOf(0L) }
    val openLogin = {
        loginOrigin = focus.current
        loginVisible = true
        exitDeadline = 0L
    }
    val dismissLogin = { loginVisible = false; restoreLogin = true }
    LaunchedEffect(session) {
        if (session == KugouSessionState.Expired && !loginVisible) {
            model.notifyUser("登录已过期，请重新扫码")
            openLogin()
        }
    }
    val destination = overlay ?: tab
    var video by remember { mutableStateOf<com.kutv.music.core.model.Track?>(null) }
    val user = account?.account?.userId
    val feeds by model.browse.collectAsStateWithLifecycle()
    LaunchedEffect(data, user) { if (data == DataConnection.READY) model.loadBrowse(user) }
    val liked by model.favoriteKeys.collectAsStateWithLifecycle()
    LaunchedEffect(user) { model.loadFavorites(user) }
    val actions = remember(user, liked, model) { SongActions(liked.orEmpty(), { track ->
        if (user == null) openLogin() else model.toggleFavorite(track, user)
    }, { track -> if (!track.mvId.isNullOrBlank()) video = track },
        { track -> model.command { playNext(track.id).also { if (it) model.notifyUser("已加入下一首播放") } } }, model::matchingVideo) }
    LaunchedEffect(loginVisible, playerVisible, restoreLogin, restoreDock) {
        if (!loginVisible && restoreLogin) {
            withFrameNanos { }
            focus.restore(loginOrigin)
            restoreLogin = false
        } else if (!playerVisible && restoreDock) {
            withFrameNanos { }
            if (playerOrigin != null) focus.restore(playerOrigin) else if (focus.hasMini) focus.mini.requestFocus() else focus.top()
            playerOrigin = null
            restoreDock = false
        }
    }
    LaunchedEffect(exitDeadline, focus.region) {
        if (exitDeadline != 0L) {
            if (focus.region == FocusRegion.NAV) delay((exitDeadline - SystemClock.uptimeMillis()).coerceAtLeast(0))
            exitDeadline = 0L
        }
    }
    BackHandler {
        when {
            loginVisible -> dismissLogin()
            playerVisible -> { playerVisible = false; restoreDock = true }
            focus.pendingEntry || focus.region != FocusRegion.NAV || overlay != null -> {
                overlay = null
                focus.top()
            }
            SystemClock.uptimeMillis() < exitDeadline -> onExit()
            else -> exitDeadline = SystemClock.uptimeMillis() + 2200L
        }
    }
    CompositionLocalProvider(LocalSongActions provides actions) {
        AppShell(
            focus = focus,
            tab = tab,
            destination = destination,
            loginVisible = loginVisible || playerVisible || video != null,
            onDestinationChange = { target ->
                exitDeadline = 0L
                focus.pendingEntry = false
                playerVisible = false
                if (target in TopDestination.tabs) {
                    tab = target
                    overlay = null
                } else overlay = target
            },
            nowPlaying = player.currentTrack,
            isPlaying = player.isPlaying,
            positionMs = player.positionMs,
            durationMs = player.durationMs,
            accountOpen = loginVisible,
            accountLabel = account?.account?.nickname?.take(8) ?: "登录",
            onAccountClick = openLogin,
            onTogglePlay = { model.command { toggle() } },
            onOpenPlayer = { playerOrigin = null; playerVisible = true },
            onPrevious = { model.command { previous() } },
            onNext = { model.command { next() } },
        ) {
            when (data) {
                DataConnection.STARTING -> LoadingContent()
                DataConnection.FAILED -> RepositoryErrorContent("本机音乐服务初始化失败", model::retryData)
                DataConnection.READY -> key(account?.account?.userId) {
                    when (destination) {
                        TopDestination.HOME, TopDestination.DISCOVER -> key(destination) {
                            BrowseDestination(destination, feeds, model.content, model::play, model::playAll,
                                { station -> if (account == null) openLogin() else model.playStation(station) },
                                model::retryBrowse, player.currentTrack)
                        }
                        TopDestination.LIBRARY -> LibraryScreen(model, account?.account, openLogin)
                        TopDestination.SEARCH -> RepositorySearchScreen(model.music, model.content, model::play)
                        TopDestination.SETTINGS -> QualitySettings(model.settings)
                        TopDestination.NOW_PLAYING -> Unit
                    }
                }
            }
        }
        val current = player.currentTrack
        LaunchedEffect(current?.id, facade) {
            if (facade != null && current == null && playerVisible) { playerVisible = false; focus.top() }
        }
        if (playerVisible && current != null) {
            val track = remember(current) { model.boundTrack(current.id) ?: current }
            val videoId = key(track.id) {
                produceState(track.mvId, track.id) { value = model.matchingVideo(track) }.value
            }
            NowPlayingScreen(player, remember(track, videoId) { track.copy(mvId = videoId) }, { model.command { seekBy(it) } },
                { model.command { toggle() } }, { model.command { previous() } }, { model.command { next() } },
                { model.command { setRepeatMode(when (state.value.repeatMode) { 0 -> "all"; 2 -> "one"; else -> "off" }) } },
                { item -> model.command { selectQueueItem(item.id) } }, model::handleMedia, loginVisible || video != null,
                { playerVisible = false; restoreDock = true })
        }
        if (video != null) NativeMvScreen(video!!, model) { video = null }
    }
    if (exitDeadline != 0L) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.padding(bottom = 86.dp).glassSurface(pillShape, true).padding(horizontal = 18.dp, vertical = 9.dp)) {
            Text("再按一次退出应用", color = glass.ink)
        }
    }
    if (loginVisible && data == DataConnection.READY) LoginPanel(model.auth, account, model::logout, dismissLogin)
}

@Composable
private fun QualitySettings(settings: TvSettingsRepository) {
    var quality by remember { mutableStateOf(settings.get().defaultQuality) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val appearance = LocalAppearance.current
        val setAppearance = LocalSetAppearance.current
        Text("外观", color = glass.ink, fontSize = 26.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Appearance.entries.forEach { option ->
                GlassButton({ setAppearance(option) }, Modifier.contentEdges(first = true, entry = option == Appearance.DARK).testTag("theme-${option.name}"),
                    selected = option == appearance) { Text(option.label) }
            }
        }
        Text("默认播放音质", color = glass.ink, fontSize = 28.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("128" to "标准", "320" to "高品", "flac" to "无损").forEach { (id, label) ->
                GlassButton(modifier = Modifier.contentEdges(last = true), onClick = {
                    settings.update(TvSettingsRepository.KEY_DEFAULT_QUALITY, id).onSuccess { quality = it.defaultQuality }
                }) { Text(if (quality == id) "$label · 已选" else label) }
            }
        }
    }
}

/** A request belongs to the visible destination and account. Leaving cancels it, retry starts a fresh load. */
@Composable
internal fun <T> RepositoryContent(load: suspend () -> Result<T>, content: @Composable (T) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    val request by rememberUpdatedState(load)
    key(attempt) {
        var response by remember { mutableStateOf<Result<T>?>(null) }
        LaunchedEffect(Unit) {
            response = try {
                Result.success(withContext(Dispatchers.IO) { request().getOrThrow() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
        val result = response
        when {
            result == null -> LoadingContent()
            result.isFailure -> RepositoryErrorContent("酷狗内容暂时不可用，请检查网络后重试") { attempt++ }
            else -> content(result.getOrThrow())
        }
    }
}

@Composable
private fun LoadingContent() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("正在准备音乐…", color = glass.ink, fontSize = 20.sp)
    }
}

@Composable
private fun RepositoryErrorContent(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("内容加载失败", color = glass.ink, fontSize = 26.sp)
        Spacer(Modifier.height(8.dp))
        Text(message, color = glass.secondary, fontSize = 15.sp)
        Spacer(Modifier.height(20.dp))
        GlassButton(onClick = onRetry, modifier = Modifier.contentEdges(first = true, last = true)) { Text("重试", color = glass.ink) }
    }
}

@Composable
internal fun LoginRequiredContent(onLogin: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("此内容需要登录", color = glass.ink, fontSize = 26.sp)
        Spacer(Modifier.height(8.dp))
        Text("使用酷狗概念版 App 扫码登录你的酷狗账号", color = glass.secondary, fontSize = 15.sp)
        Spacer(Modifier.height(20.dp))
        GlassButton(onClick = onLogin, modifier = Modifier.contentEdges(first = true, last = true)) { Text("登录", color = glass.ink) }
    }
}
