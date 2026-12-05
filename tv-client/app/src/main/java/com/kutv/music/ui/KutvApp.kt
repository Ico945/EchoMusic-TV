package com.kutv.music.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.application.playback.PlayerSnapshot
import com.kutv.music.application.settings.TvSettingsRepository
import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.Track
import com.kutv.music.direct.KugouSessionState
import com.kutv.music.ui.components.HomeHeroSkeleton
import com.kutv.music.ui.components.PosterShelfSkeleton
import com.kutv.music.ui.components.TvStatePanel
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

@Immutable
internal data class ToastNotice(
    val id: Long,
    val text: String,
    val isError: Boolean = false,
)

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

    // 递增 id 的悬浮玻璃轻提示，连续触发相同文案也能重置倒计时，避免竞态秒关
    val message by model.message.collectAsStateWithLifecycle()
    var banner by remember { mutableStateOf<ToastNotice?>(null) }
    var noticeSeq by remember { mutableLongStateOf(0L) }

    LaunchedEffect(message, player.error?.errorId) {
        val errorText = player.error?.message
        val text = message ?: errorText ?: return@LaunchedEffect
        val isErr = message == null && errorText != null
        noticeSeq++
        banner = ToastNotice(id = noticeSeq, text = text, isError = isErr)
        if (message != null) model.dismissMessage()
        else player.error?.let { facade?.clearError(it.errorId) }
    }
    LaunchedEffect(banner?.id) {
        if (banner != null) {
            delay(TvMotion.BannerMs)
            banner = null
        }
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
    val actions = remember(user, liked, model) {
        SongActions(
            favorites = liked.orEmpty(),
            favorite = { track ->
                if (user == null) openLogin() else model.toggleFavorite(track, user)
            },
            mv = { track -> if (!track.mvId.isNullOrBlank()) video = track },
            enqueue = { track ->
                model.command { playNext(track.id).also { if (it) model.notifyUser("已加入下一首播放") } }
            },
            findVideo = model::matchingVideo,
        )
    }

    LaunchedEffect(loginVisible, playerVisible, restoreLogin, restoreDock) {
        if (!loginVisible && restoreLogin) {
            withFrameNanos { }
            focus.restore(loginOrigin)
            restoreLogin = false
        } else if (!playerVisible && restoreDock) {
            withFrameNanos { }
            if (playerOrigin != null) focus.restore(playerOrigin)
            else if (focus.hasMini) focus.mini.requestFocus()
            else focus.top()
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
            playerVisible -> {
                playerVisible = false
                restoreDock = true
            }
            focus.pendingEntry || focus.region != FocusRegion.NAV || overlay != null -> {
                overlay = null
                focus.top()
            }
            SystemClock.uptimeMillis() < exitDeadline -> onExit()
            else -> exitDeadline = SystemClock.uptimeMillis() + 2200L
        }
    }

    val fullscreenActive = loginVisible || playerVisible || video != null
    val shellToastText = when {
        fullscreenActive -> null
        exitDeadline != 0L -> "再按一次退出应用"
        else -> banner?.text
    }
    val shellToastError = exitDeadline == 0L && banner?.isError == true
    CompositionLocalProvider(LocalSongActions provides actions) {
        AppShell(
            focus = focus,
            tab = tab,
            destination = destination,
            loginVisible = fullscreenActive,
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
            toastMessage = shellToastText,
            toastIsError = shellToastError,
            onOpenPlayerFromShortcut = { playerOrigin = focus.current; playerVisible = true },
        ) {
            when (data) {
                DataConnection.STARTING -> LoadingContent()
                DataConnection.FAILED -> RepositoryErrorContent("本机音乐服务初始化失败", model::retryData)
                DataConnection.READY -> key(account?.account?.userId) {
                    val playTrack: (Track, List<Track>, TrackPageContinuation?) -> Unit = { track, queueTracks, continuation ->
                        if (account == null && track.source is PlaybackSource.Kugou) {
                            model.notifyUser("请先登录酷狗账号后播放")
                            openLogin()
                        } else {
                            model.play(track, queueTracks, continuation)
                        }
                    }
                    val playQueue: (List<Track>, TrackPageContinuation?) -> Unit = { queueTracks, continuation ->
                        if (account == null && queueTracks.any { it.source is PlaybackSource.Kugou }) {
                            model.notifyUser("请先登录酷狗账号后播放")
                            openLogin()
                        } else {
                            model.playAll(queueTracks, continuation)
                        }
                    }
                    when (destination) {
                        TopDestination.HOME, TopDestination.DISCOVER -> key(destination) {
                            BrowseDestination(
                                page = destination,
                                feeds = feeds,
                                repo = model.content,
                                play = playTrack,
                                playAll = playQueue,
                                tune = { station -> if (account == null) openLogin() else model.playStation(station) },
                                retry = model::retryBrowse,
                                current = player.currentTrack,
                            )
                        }
                        TopDestination.LIBRARY -> LibraryScreen(model, account?.account, openLogin)
                        TopDestination.SEARCH -> RepositorySearchScreen(model.music, model.content, playTrack)
                        TopDestination.SETTINGS -> QualitySettings(model.settings, model::notifyUser)
                        TopDestination.NOW_PLAYING -> Unit
                    }
                }
            }
        }

        val current = player.currentTrack
        val keepFullscreenAwake = (playerVisible && current != null) || video != null
        val hostView = androidx.compose.ui.platform.LocalView.current
        val hostWindow = remember(hostView) { hostView.context.findActivity()?.window }
        DisposableEffect(hostView, hostWindow, keepFullscreenAwake) {
            val previousKeepScreenOn = hostView.keepScreenOn
            if (keepFullscreenAwake) {
                hostView.keepScreenOn = true
                hostWindow?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onDispose {
                if (keepFullscreenAwake) {
                    hostView.keepScreenOn = previousKeepScreenOn
                    hostWindow?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
        LaunchedEffect(current?.id, facade) {
            if (facade != null && current == null && playerVisible) {
                playerVisible = false
                focus.top()
            }
        }
        if (playerVisible && current != null) {
            val bound = remember(current) { model.boundTrack(current.id) }
            val track = remember(current, bound) {
                if (bound == null) current
                else bound.copy(
                    artworkUri = bound.artworkUri.ifBlank { current.artworkUri },
                    album = bound.album.ifBlank { current.album },
                )
            }
            val videoId = key(track.id) {
                produceState(track.mvId, track.id) { value = model.matchingVideo(track) }.value
            }
            NowPlayingScreen(
                player = player,
                track = remember(track, videoId) { track.copy(mvId = videoId) },
                seek = { model.command { seekBy(it) } },
                toggle = { model.command { toggle() } },
                previous = { model.command { previous() } },
                next = { model.command { next() } },
                mode = {
                    model.command {
                        setRepeatMode(when (state.value.repeatMode) { 0 -> "all"; 2 -> "one"; else -> "off" })
                    }
                },
                select = { item -> model.command { selectQueueItem(item.id) } },
                media = model::handleMedia,
                suspended = loginVisible || video != null,
                externalToast = if (video == null && !loginVisible) banner else null,
                fallbackArtworkUri = current.artworkUri,
                close = {
                    playerVisible = false
                    restoreDock = true
                },
            )
        }
        if (video != null) {
            NativeMvScreen(
                track = video!!,
                model = model,
                externalToast = if (!loginVisible) banner else null,
            ) { video = null }
        }
    }

    if (loginVisible && data == DataConnection.READY) {
        LoginPanel(model.auth, account, model::logout, dismissLogin)
    }
}

@Composable
private fun QualitySettings(
    settings: TvSettingsRepository,
    onNotify: (String) -> Unit,
) {
    val currentSettings by settings.state.collectAsStateWithLifecycle()
    val quality = currentSettings.defaultQuality
    val appearance = LocalAppearance.current
    val setAppearance = LocalSetAppearance.current
    val fontScale = LocalFontScale.current
    val setFontScale = LocalSetFontScale.current
    val cardShape = RoundedCornerShape(TvRadius.LG)
    val qualityOptions = remember {
        listOf(
            "128" to "标准 128k",
            "320" to "高品 320k",
            "flac" to "无损 FLAC",
        )
    }
    val currentQualityLabel = qualityOptions.firstOrNull { it.first == quality }?.second ?: "标准 128k"

    LazyColumn(
        Modifier.fillMaxSize().fadingListEdges(),
        contentPadding = browsePadding(),
        verticalArrangement = Arrangement.spacedBy(TvSpace.MD),
    ) {
        item {
            Text(
                text = "设置",
                color = glass.ink,
                fontSize = TvType.PageTitle,
                lineHeight = TvType.PageTitleLine,
                fontWeight = FontWeight.Bold,
            )
        }

        // 分组 1：外观主题
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(glass.surfaceRaised, cardShape)
                    .padding(horizontal = TvSpace.LG, vertical = TvSpace.MD),
                verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(TvSpace.XXS)) {
                    Text(
                        text = "外观",
                        color = glass.ink,
                        fontSize = TvType.SectionTitle,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "选择适合客厅光线环境的深浅视觉风格（当前：${appearance.label}）",
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        lineHeight = TvType.BodyLine,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
                    Appearance.entries.forEach { option ->
                        val isSelected = option == appearance
                        GlassButton(
                            onClick = {
                                setAppearance(option)
                                onNotify("外观已切换为${option.label}")
                            },
                            modifier = Modifier
                                .contentEdges(first = true, entry = option == Appearance.DARK)
                                .testTag("theme-${option.name}"),
                            selected = isSelected,
                            emphasis = if (isSelected) ButtonEmphasis.PRIMARY else ButtonEmphasis.SECONDARY,
                        ) {
                            Text(
                                text = option.label,
                                fontSize = TvType.Title,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }

        // 分组 2：界面字体大小
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(glass.surfaceRaised, cardShape)
                    .padding(horizontal = TvSpace.LG, vertical = TvSpace.MD),
                verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(TvSpace.XXS)) {
                    Text(
                        text = "字体大小",
                        color = glass.ink,
                        fontSize = TvType.SectionTitle,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "全局缩放界面文案与歌词字号，适配不同客厅观看距离（当前：${fontScale.label}）",
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        lineHeight = TvType.BodyLine,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
                    FontScale.entries.forEach { option ->
                        val isSelected = option == fontScale
                        GlassButton(
                            onClick = {
                                setFontScale(option)
                                onNotify("字体大小已设为${option.label}")
                            },
                            modifier = Modifier.testTag("font-${option.name}"),
                            selected = isSelected,
                            emphasis = if (isSelected) ButtonEmphasis.PRIMARY else ButtonEmphasis.SECONDARY,
                        ) {
                            Text(
                                text = option.label,
                                fontSize = TvType.Title,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }

        // 分组 3：默认播放音质
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(glass.surfaceRaised, cardShape)
                    .padding(horizontal = TvSpace.LG, vertical = TvSpace.MD),
                verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(TvSpace.XXS)) {
                    Text(
                        text = "默认播放音质",
                        color = glass.ink,
                        fontSize = TvType.SectionTitle,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "高品与无损音质需酷狗账号权益及稳定网络环境（当前：$currentQualityLabel）",
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        lineHeight = TvType.BodyLine,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
                    qualityOptions.forEach { (id, label) ->
                        val isSelected = quality == id
                        GlassButton(
                            onClick = {
                                settings.update(TvSettingsRepository.KEY_DEFAULT_QUALITY, id)
                                    .onSuccess { onNotify("默认音质已设为 $label") }
                                    .onFailure { onNotify("音质设置保存失败，请重试") }
                            },
                            modifier = Modifier
                                .contentEdges(last = true)
                                .testTag("quality-$id"),
                            selected = isSelected,
                            emphasis = if (isSelected) ButtonEmphasis.PRIMARY else ButtonEmphasis.SECONDARY,
                        ) {
                            Text(
                                text = label,
                                fontSize = TvType.Title,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "遥控器提示：方向键浏览，确认键播放，返回键快速回到顶部导航，菜单键或顶部「播放中」入口随时直达全屏歌词",
                color = glass.tertiary,
                fontSize = TvType.Body,
                lineHeight = TvType.BodyLine,
            )
        }
    }
}

/** A request belongs to the visible destination and account. Leaving cancels it, retry starts a fresh load. */
@Composable
internal fun <T> RepositoryContent(
    load: suspend () -> Result<T>,
    loading: @Composable () -> Unit = { LoadingContent() },
    content: @Composable (T) -> Unit,
) {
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
            result == null -> loading()
            result.isFailure -> RepositoryErrorContent("酷狗内容暂时不可用，请检查网络后重试") { attempt++ }
            else -> content(result.getOrThrow())
        }
    }
}

@Composable
private fun LoadingContent() {
    Column(
        modifier = Modifier.fillMaxSize().padding(browsePadding()),
        verticalArrangement = Arrangement.spacedBy(TvSpace.LG),
    ) {
        HomeHeroSkeleton(Modifier.padding(horizontal = TvSpace.SM).height(144.dp))
        PosterShelfSkeleton("正在准备音乐…")
    }
}

@Composable
private fun RepositoryErrorContent(message: String, onRetry: () -> Unit) {
    TvStatePanel(
        iconRes = R.drawable.ic_music_note,
        title = "内容加载失败",
        message = message,
        actionLabel = "重试",
        onAction = onRetry,
        actionModifier = Modifier.contentEdges(first = true, last = true),
    )
}

@Composable
internal fun LoginRequiredContent(onLogin: () -> Unit) {
    TvStatePanel(
        iconRes = R.drawable.ic_nav_user,
        title = "此内容需要登录",
        message = "使用酷狗概念版 App 扫码登录你的酷狗账号",
        actionLabel = "登录",
        onAction = onLogin,
        actionModifier = Modifier.contentEdges(first = true, last = true),
    )
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
